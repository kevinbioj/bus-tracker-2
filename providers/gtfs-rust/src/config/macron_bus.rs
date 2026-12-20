use super::shared::{constant, last_served_stop_name, no_vehicle_ref, odbl};
use super::{Configuration, ExcludeScheduled, Mode, RealtimeResource, SourceOptions};

pub fn configuration() -> Configuration {
    let mut flixbus = SourceOptions::new("flixbus", "https://gtfs.gis.flix.tech/gtfs_generic_eu.zip");
    flixbus.license = odbl();
    flixbus.realtime_resources = vec![RealtimeResource::new("https://rt.flix.baguette.pirnet.si/rt.pb")];
    flixbus.exclude_scheduled = ExcludeScheduled::Always;
    flixbus.mode = Mode::NoTu;
    flixbus.gtfs.ignore_blocks = true;
    flixbus.get_network_ref = constant("FLIXBUS");
    flixbus.get_destination = Some(last_served_stop_name());
    no_vehicle_ref(&mut flixbus);
    flixbus.is_valid_journey = Some(Box::new(|journey| journey.line.is_some()));

    Configuration {
        id: "macron-bus",
        compute_delay_ms: 15_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![flixbus],
    }
}
