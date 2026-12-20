use std::sync::Arc;

use super::shared::{constant, licence_ouverte_2, pad_start};
use super::{Configuration, Mode, RealtimeResource, SourceOptions};
use crate::model::gtfs::RouteType;
use crate::model::journey::CallStatus;
use crate::util::js::js_number;

const TNI_OPERATED_LINE_IDS: &[&str] = &[
    "06", "13", "14", "27", "28", "33", "35", "36", "37", "38", "42", "44", "45", "46", "47", "48", "49", "50", "51",
    "60", "89",
];
const UNHONORED_DEPARTED_SINCE_MS: i64 = 5 * 60 * 1000;
const ASSIGNED_VEHICLE_MAX_POSITION_AGE_MS: i64 = 5 * 60 * 1000;

fn is_tni_vehicle(id: f64) -> bool {
    (421.0..=435.0).contains(&id) || (670.0..=685.0).contains(&id) || (734.0..=736.0).contains(&id)
}

fn strip_agency_prefix(id: &str) -> String {
    for prefix in ["TCAR:", "TAE:", "TNI:"] {
        if let Some(stripped) = id.strip_prefix(prefix) {
            return stripped.to_owned();
        }
    }
    id.to_owned()
}

fn tae_line(prefix: &str) -> Option<&'static str> {
    Some(match prefix {
        "1" => "A",
        "2" => "B",
        "3" => "C",
        "4" => "F9",
        "6" => "F",
        "7" => "G",
        "9" => "I",
        "8" => "SCO",
        _ => return None,
    })
}

fn voiture_number(block: &str, route_id: &str) -> Option<String> {
    let mut parts = block.split(':');
    let operator = parts.next()?;
    let number = parts.next();
    if operator == "TCAR" && route_id != "99" {
        let number = number?;
        let units: Vec<u16> = number.encode_utf16().collect();
        let split = units.len().min(2);
        return Some(format!(
            "{}-{}",
            String::from_utf16_lossy(&units[..split]),
            String::from_utf16_lossy(&units[split..])
        ));
    }
    if operator == "TAE" {
        let number = number?;
        let first = number.chars().next().map(|c| c.to_string()).unwrap_or_default();
        let Some(line) = tae_line(&first) else {
            return Some(number.to_owned());
        };
        let rest: String = number.chars().skip(1).collect();
        return Some(format!("{line}-{}", pad_start(&rest, 2, '0')));
    }
    if operator == "TNI" && number.is_some_and(|number| number.contains('-')) {
        let mut pieces = number?.split('-');
        let line = pieces.next().unwrap_or_default();
        let voiture = pieces.next().unwrap_or_default();
        return Some(format!("{line}-{}", pad_start(voiture, 2, '0')));
    }
    None
}

pub fn configuration() -> Configuration {
    let mut astuce = SourceOptions::new("astuce", "https://gtfs.bus-tracker.fr/astuce-global.zip");
    astuce.license = licence_ouverte_2();
    astuce.realtime_resources = vec![RealtimeResource::new("https://gtfs.bus-tracker.fr/gtfs-rt/tcar/?tae=1&tni=1")];
    astuce.mode = Mode::NoTu;
    astuce.passed_call_detection = Some("VEHICLE");
    astuce.gtfs.post_load = Some(Box::new(|gtfs| {
        if let Some(&metro) = gtfs.route_by_id.get("TCAR:90") {
            gtfs.routes[metro as usize].route_type = RouteType::Subway;
        }
        let calypso = gtfs.route_by_id.get("TCAR:99").copied();
        let block: Arc<str> = Arc::from("TCAR:99-01");
        let valid: Vec<u32> = gtfs.trip_by_id.values().copied().collect();
        for trip in valid {
            if Some(gtfs.trips[trip as usize].route) == calypso {
                gtfs.trips[trip as usize].block = Some(block.clone());
            }
        }
        for stop in &mut gtfs.stops {
            if matches!(&*stop.name, "Boulingrin" | "Gare Routière") {
                continue;
            }
            stop.platform_code = None;
        }
    }));
    astuce.get_ahead_time =
        Some(Box::new(
            |journey| if journey.is_some_and(|journey| &*journey.route().id == "TCAR:99") { 300.0 } else { 60.0 },
        ));
    astuce.get_network_ref = constant("ASTUCE");
    astuce.get_operator_ref = Some(Box::new(|journey, vehicle| {
        let agency = match journey {
            Some(journey) => Some(journey.agency_id().to_owned()),
            None => vehicle
                .and_then(|vehicle| vehicle.id.as_deref())
                .map(|id| id.split(':').next().unwrap_or("").to_owned()),
        };
        if matches!(agency.as_deref(), Some("TAE" | "TNI")) {
            return agency;
        }
        if let Some(journey) = journey
            && TNI_OPERATED_LINE_IDS.contains(&strip_agency_prefix(&journey.route().id).as_str())
        {
            return Some("TNI".to_owned());
        }
        if let Some(vehicle) = vehicle
            && is_tni_vehicle(js_number(&strip_agency_prefix(vehicle.id.as_deref().unwrap_or("undefined"))))
        {
            return Some("TNI".to_owned());
        }
        Some("TCAR".to_owned())
    }));
    astuce.get_vehicle_ref = Some(Box::new(|vehicle, _| Some(strip_agency_prefix(vehicle?.id.as_deref()?))));
    astuce.get_voiture_number = Some(Box::new(|journey, _| {
        let journey = journey?;
        voiture_number(journey.block()?, &journey.route().id)
    }));
    astuce.get_destination = Some(Box::new(|journey, vehicle| {
        if let Some(label) = vehicle.and_then(|vehicle| vehicle.label.as_deref()).filter(|label| !label.is_empty()) {
            return Some(label.to_owned());
        }
        let journey = journey?;
        let calls = journey.calls();
        let call = calls.iter().rev().find(|call| call.status != CallStatus::Skipped)?;
        let stop = journey.stop(call);
        match &stop.platform_code {
            Some(platform) if !platform.is_empty() && &*stop.name == "Boulingrin" => {
                Some(format!("{} {platform}", stop.name))
            }
            _ => Some(stop.name.to_string()),
        }
    }));
    astuce.map_line_ref = Some(Box::new(strip_agency_prefix));
    astuce.is_potentially_canceled = Some(Box::new(|context| {
        let journey = context.journey;
        if !["TCAR", "TAE"].iter().any(|prefix| journey.block().is_some_and(|block| block.starts_with(prefix))) {
            return false;
        }
        if journey.vehicle_descriptor().is_some() {
            return false;
        }
        if journey
            .last_vehicle_position_at_ms()
            .is_some_and(|at| context.now_ms - at <= ASSIGNED_VEHICLE_MAX_POSITION_AGE_MS)
        {
            return false;
        }
        context.now_ms - journey.origin_departure_ms() >= UNHONORED_DEPARTED_SINCE_MS
    }));

    Configuration {
        id: "rouen",
        compute_delay_ms: 5_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![astuce],
    }
}
