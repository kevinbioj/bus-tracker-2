use regex::Regex;

use super::{Configuration, Mode, RealtimeResource, SourceOptions};

pub fn configuration() -> Configuration {
    let trip_id_pattern = Regex::new(r"^[0-9]+_[^_]+_([0-9]{3})[0-9]{5}$").unwrap();

    let mut tcl = SourceOptions::new("tcl", "https://gtfs.bus-tracker.fr/tcl.zip");
    tcl.realtime_resources = vec![RealtimeResource::new("https://gtfs.bus-tracker.fr/gtfs-rt/tcl/")];
    tcl.gtfs.filter_trips = Some(Box::new(|view| &*view.route.id != "T36"));
    tcl.mode = Mode::NoTu;
    tcl.append_trip_update_information = true;
    tcl.get_network_ref = Box::new(|_, _, _| Some("TCL".to_owned()));
    tcl.get_operator_ref = Some(Box::new(|_, vehicle| {
        let id = vehicle?.id.as_deref().filter(|id| !id.is_empty())?;
        id.split(':').next().filter(|operator| !operator.is_empty()).map(str::to_owned)
    }));
    tcl.get_vehicle_ref = Some(Box::new(|vehicle, _| {
        let number = vehicle?.id.as_deref().unwrap_or_default().split(':').nth(1)?;
        if number.starts_with("UNKNOWN_") {
            return None;
        }
        Some(number.to_owned())
    }));
    tcl.get_voiture_number = Some(Box::new(move |journey, _| {
        let journey = journey?;
        let captures = trip_id_pattern.captures(journey.trip_id())?;
        let number: u32 = captures[1].parse().ok()?;
        Some(format!("{number:02}"))
    }));

    Configuration {
        id: "lyon",
        compute_delay_ms: 10_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![tcl],
    }
}
