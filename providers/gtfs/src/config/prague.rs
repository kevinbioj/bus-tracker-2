use super::shared::{constant, label_vehicle_ref, rt, source};
use super::{Configuration, ExcludeScheduled, Mode};
use crate::util::js::js_number;

fn is_tramway_route(route_id: &str) -> bool {
    if matches!(route_id, "L58" | "L59") {
        return false;
    }
    let number = js_number(route_id.get(1..).unwrap_or(""));
    (1.0..=99.0).contains(&number)
}

pub fn configuration() -> Configuration {
    let mut prague = source(
        "prague",
        None,
        "https://data.pid.cz/PID_GTFS.zip",
        vec![rt("https://api.golemio.cz/v2/vehiclepositions/gtfsrt/pid_feed.pb")],
    );
    prague.exclude_scheduled = ExcludeScheduled::Always;
    prague.mode = Mode::NoTu;
    prague.get_network_ref = constant("PID");
    prague.gtfs.map_fare = Some(Box::new(|id| {
        let name = match id.split('_').next() {
            Some("T30") => "30 min",
            Some("T90") => "90 min",
            _ => "Ticket",
        };
        Some(name.to_owned())
    }));
    label_vehicle_ref(&mut prague);
    prague.map_vehicle_position = Some(Box::new(|mut vehicle, _| {
        let route_id = vehicle.trip.as_ref()?.route_id.clone().unwrap_or_else(|| "undefined".to_owned());
        if is_tramway_route(&route_id)
            && let Some(descriptor) = vehicle.vehicle.as_mut()
        {
            descriptor.label = Some(format!("tram-{}", descriptor.label.as_deref().unwrap_or("undefined")));
        }
        Some(vehicle)
    }));

    Configuration { id: "prague", compute_delay_ms: 30_000, sources: vec![prague] }
}
