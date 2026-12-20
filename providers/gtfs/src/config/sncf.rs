use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use super::shared::{last_served_stop_name, odbl, split_nth_or_undefined};
use super::siri_lite;
use super::{Configuration, ExcludeScheduled, RealtimeResource, SourceOptions, StopArrivals};
use crate::model::rt::{EntitySelector, TripDescriptor};
use crate::util::js::js_slice;

const GTFS_RT_TRIP_UPDATES_URL: &str = "https://proxy.transport.data.gouv.fr/resource/sncf-gtfs-rt-trip-updates";
const SIRI_LITE_ESTIMATED_TIMETABLE_URL: &str =
    "https://proxy.transport.data.gouv.fr/resource/sncf-siri-lite-estimated-timetable";
const SIRI_LITE_REFRESH_INTERVAL: Duration = Duration::from_secs(60);

const EXCLUDED_ROUTES: &[&str] = &[
    "FR:Line::468ae350-abdc-4193-8de6-62521e916759::BUS:",
    "FR:Line::468ae350-abdc-4193-8de6-62521e916759:",
    "OCESN-87444372-87693325:BUS:",
    "FR:Line::75b8e6bc-5b7a-4ea6-96ba-d2ae6b4d0c47::BUS:",
    "OCESN-87693325-87413013:BUS:",
    "OCESN-87413013-87693325:BUS:",
    "OCESN-87693325-87444372:BUS:",
    "FR:Line::2605eb39-8779-45db-9cd8-ee1564cf4744:",
    "FR:Line::2605eb39-8779-45db-9cd8-ee1564cf4744::BUS:",
];

fn last_index_of(value: &str, pattern: char) -> i64 {
    value.rfind(pattern).map(|index| index as i64).unwrap_or(-1)
}

fn strip_last_segment(value: &str) -> String {
    js_slice(value, 0, Some(last_index_of(value, ':'))).to_owned()
}

fn train_number_of_vehicle_ref(vehicle_ref: &str) -> Option<String> {
    let index = vehicle_ref.find(":Vehicle:")?;
    let rest = &vehicle_ref[index + ":Vehicle:".len()..];
    let rest = match vehicle_ref.rfind(":Vehicle:") {
        Some(last) if last != index => &vehicle_ref[last + ":Vehicle:".len()..],
        _ => rest,
    };
    if rest.is_empty() { None } else { Some(rest.to_owned()) }
}

pub fn configuration() -> Configuration {
    siri_lite::start_polling(SIRI_LITE_ESTIMATED_TIMETABLE_URL, SIRI_LITE_REFRESH_INTERVAL);
    let internal_ids: Arc<Mutex<HashMap<String, Vec<String>>>> = Arc::new(Mutex::new(HashMap::new()));

    let mut sncf = SourceOptions::new("sncf", "https://1.gtfs.download/sncf/sncf.zip");
    sncf.license = odbl();
    sncf.realtime_resources = vec![
        RealtimeResource::new(GTFS_RT_TRIP_UPDATES_URL),
        RealtimeResource::polled("https://proxy.transport.data.gouv.fr/resource/sncf-gtfs-rt-service-alerts", 120_000),
    ];
    sncf.exclude_scheduled = ExcludeScheduled::Always;
    sncf.gtfs.filter_trips = Some(Box::new(|view| !EXCLUDED_ROUTES.contains(&&*view.route.id)));
    let ids = internal_ids.clone();
    sncf.gtfs.post_load = Some(Box::new(move |gtfs| {
        gtfs.rename_trips(strip_last_segment);
        let mut groups: HashMap<String, Vec<String>> = HashMap::new();
        for key in gtfs.trip_by_id.keys() {
            let prefix = js_slice(key, 0, Some(key.find('F').map(|index| index as i64).unwrap_or(-1) + 1));
            groups.entry(prefix.to_owned()).or_default().push(key.to_string());
        }
        *ids.lock().unwrap() = groups;
    }));
    sncf.gtfs.ignore_blocks = true;
    sncf.get_ahead_time = Some(Box::new(|_| 600.0));
    sncf.get_network_ref = Box::new(|journey, _, _| {
        let agency = journey.map(|journey| journey.agency_id().to_owned());
        Some(match agency.as_deref() {
            Some("22") => "SOLEA".to_owned(),
            Some(agency) => format!("SNCF-{agency}"),
            None => "SNCF-UKN".to_owned(),
        })
    });
    sncf.get_vehicle_ref = Some(Box::new(|_, journey| journey?.headsign().map(str::to_owned)));
    sncf.has_real_vehicles = Some(false);
    sncf.stop_arrivals = StopArrivals::All;
    sncf.get_destination = Some(last_served_stop_name());
    sncf.map_stop_ref = Some(Box::new(|stop_ref| match stop_ref.strip_prefix("StopArea:OCE") {
        Some(rest) => rest.to_owned(),
        None => split_nth_or_undefined(stop_ref, "-", 1),
    }));
    let ids = internal_ids.clone();
    sncf.map_alert = Some(Box::new(move |mut alert, _| {
        let ids = ids.lock().unwrap();
        alert.informed_entity = alert
            .informed_entity
            .iter()
            .flat_map(|entity| {
                let Some(trip_id) = entity.trip.as_ref().and_then(|trip| trip.trip_id.as_deref()) else {
                    return Vec::new();
                };
                ids.get(trip_id)
                    .map(|trip_ids| {
                        trip_ids
                            .iter()
                            .map(|trip_id| EntitySelector {
                                trip: Some(TripDescriptor { trip_id: Some(trip_id.clone()), ..Default::default() }),
                                ..Default::default()
                            })
                            .collect()
                    })
                    .unwrap_or_default()
            })
            .collect();
        Some(alert)
    }));
    sncf.map_trip_update = Some(Box::new(|mut trip_update, _| {
        let trip_id = trip_update.trip.trip_id.clone().unwrap_or_else(|| "undefined".to_owned());
        trip_update.trip.trip_id = Some(strip_last_segment(&trip_id));
        Some(trip_update)
    }));
    sncf.is_valid_journey = Some(Box::new(|journey| {
        let Some(train_number) = journey.vehicle_ref.as_deref().and_then(train_number_of_vehicle_ref) else {
            return true;
        };
        let journeys = siri_lite::journeys().read().unwrap().clone();
        let Some(siri_journey) = journeys.get(&train_number) else {
            return true;
        };
        let Some(calls) = journey.calls.as_mut() else {
            return true;
        };
        let platforms = siri_lite::platforms_by_stop_ref(siri_journey, false);
        for call in calls {
            if let Some(platform) = platforms.get(&siri_lite::normalize_stop_ref(&call.stop_ref))
                && !platform.is_empty()
            {
                call.platform_name = Some(platform.clone());
            }
        }
        true
    }));
    sncf.map_stop_departure = Some(Box::new(|mut departure, journey| {
        let Some(train_number) = journey.headsign() else {
            return departure;
        };
        let journeys = siri_lite::journeys().read().unwrap().clone();
        let Some(siri_journey) = journeys.get(train_number) else {
            return departure;
        };
        let platforms = siri_lite::platforms_by_stop_ref(siri_journey, true);
        if let Some(platform) = platforms.get(&siri_lite::normalize_stop_ref(&departure.stop_ref))
            && !platform.is_empty()
        {
            departure.platform_name = Some(platform.clone());
        }
        departure
    }));

    Configuration {
        id: "sncf",
        compute_delay_ms: 15_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![sncf],
    }
}
