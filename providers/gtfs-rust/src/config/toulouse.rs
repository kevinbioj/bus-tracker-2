use std::sync::Arc;

use super::shared::{constant, odbl};
use super::{Configuration, ExcludeScheduled, Mode, RealtimeResource, SourceOptions};
use crate::model::gtfs::{StaticGtfs, Stop};
use crate::util::js::js_number;

const STATIC_HREF: &str =
    "https://data.toulouse-metropole.fr/explore/dataset/tisseo-gtfs/files/fc1dda89077cf37e4f7521760e0ef4e9/download/";

const ST_LINES: &[&str] = &[
    "CIMTR", "VILLE", "25", "26", "30", "31", "31p", "32", "33", "35", "40", "41", "42", "43", "46", "49", "50", "51",
    "53", "55", "69", "71", "74", "75", "80", "82", "109", "101", "102", "103", "104", "107", "109", "110", "111",
    "112", "113", "114", "115", "116", "117", "121", "126", "130", "131", "132", "150", "151", "169", "201", "202",
    "204", "205", "301", "302", "303", "304", "305", "306", "310", "311", "312", "313", "314", "315", "316", "317",
    "318", "320", "321", "401", "402", "403",
];

fn enrich_stops(gtfs: &mut StaticGtfs) {
    let Ok(handle) = tokio::runtime::Handle::try_current() else {
        return;
    };
    let text = handle.block_on(async {
        let response = crate::download::http()
            .get(crate::download::fetched_url("https://gtfs.bus-tracker.fr/tisseo_stops.txt"))
            .send()
            .await
            .ok()?;
        if !response.status().is_success() {
            return None;
        }
        response.text().await.ok()
    });
    let Some(text) = text else {
        return;
    };
    let mut reader = csv::ReaderBuilder::new().flexible(true).from_reader(text.as_bytes());
    let Ok(headers) = reader.headers().cloned() else {
        return;
    };
    let column = |name: &str| headers.iter().position(|header| header == name);
    let (id, name, lat, lon) = (column("stop_id"), column("stop_name"), column("stop_lat"), column("stop_lon"));
    for record in reader.records().flatten() {
        if record.iter().all(|field| field.is_empty()) {
            continue;
        }
        let field = |index: Option<usize>| index.and_then(|index| record.get(index));
        let stop_id = field(id).unwrap_or("undefined");
        gtfs.add_stop(Stop {
            id: Arc::from(stop_id),
            name: Arc::from(field(name).unwrap_or("undefined")),
            latitude: field(lat).map(js_number).unwrap_or(f64::NAN),
            longitude: field(lon).map(js_number).unwrap_or(f64::NAN),
            platform_code: None,
            time_zone: None,
            parent_station_id: None,
            wheelchair_boarding: None,
            code: None,
        });
    }
}

fn common(id: &'static str) -> SourceOptions {
    let mut source = SourceOptions::new(id, STATIC_HREF);
    source.license = odbl();
    source.append_trip_update_information = true;
    source.gtfs.post_load = Some(Box::new(enrich_stops));
    source.map_line_ref = Some(Box::new(|line_ref| {
        let rest = match line_ref.find(':') {
            Some(index) => &line_ref[index + 1..],
            None => line_ref,
        };
        format!("GTFS:{rest}")
    }));
    source.map_stop_ref = Some(Box::new(|stop_ref| match stop_ref.find(':') {
        Some(index) => stop_ref[index + 1..].to_owned(),
        None => stop_ref.to_owned(),
    }));
    source.get_network_ref = constant("TISSEO");
    source.get_operator_ref = Some(Box::new(|_, vehicle| {
        let id = vehicle?.id.as_deref()?;
        let operator = id.split(':').next().unwrap_or("");
        matches!(operator, "ALCIS" | "NEGOTI" | "TRANSDEV" | "VERDIE").then(|| operator.to_owned())
    }));
    source.map_trip_update = Some(Box::new(|mut trip_update, _| {
        if trip_update.trip.route_id.as_deref() == Some("line:204")
            && let Some(vehicle) = trip_update.vehicle.as_mut()
            && let Some(id) = vehicle.id.as_deref()
        {
            vehicle.id = Some(id.split(':').next().unwrap_or("").to_owned());
        }
        Some(trip_update)
    }));
    source.is_non_commercial_trip_update = Some(Box::new(|trip_update| {
        trip_update.trip_properties.as_ref().and_then(|properties| properties.trip_headsign.as_deref())
            == Some("Non commercial")
    }));
    source.get_vehicle_ref =
        Some(Box::new(|vehicle, _| vehicle.and_then(|vehicle| vehicle.label.clone().or_else(|| vehicle.id.clone()))));
    source.is_valid_journey = Some(Box::new(|journey| {
        journey.line.as_ref().is_some_and(|line| line.number == "13")
            || journey.id.contains("VehicleTracking")
            || journey.calls.as_ref().is_some_and(|calls| calls.iter().all(|call| call.expected_time.is_none()))
    }));
    source
}

pub fn configuration() -> Configuration {
    let mut toulouse = common("toulouse");
    toulouse.realtime_resources = vec![RealtimeResource::new("https://api.tisseo.fr/opendata/gtfsrt/GtfsRt.pb")];
    toulouse.added_trip_shape_matching = true;
    toulouse.exclude_scheduled = ExcludeScheduled::When(Box::new(|_, route| !matches!(&*route.name, "A" | "B")));

    let mut toulouse_st = common("toulouse-st");
    toulouse_st.realtime_resources = vec![
        RealtimeResource::new("https://1.gtfs.download/tisseo/vehicle_positions.pb"),
        RealtimeResource::new("https://1.gtfs.download/tisseo/trip_updates.pb"),
    ];
    toulouse_st.mode = Mode::NoTu;
    toulouse_st.exclude_scheduled = ExcludeScheduled::When(Box::new(|_, route| !ST_LINES.contains(&&*route.name)));

    Configuration {
        id: "toulouse",
        compute_delay_ms: 10_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![toulouse, toulouse_st],
    }
}
