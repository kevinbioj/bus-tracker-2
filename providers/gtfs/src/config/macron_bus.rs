use super::shared::{constant, last_served_stop_name, no_vehicle_ref, odbl, rt, source};
use super::{Configuration, ExcludeScheduled, Mode};

pub fn configuration() -> Configuration {
    let mut flixbus = source(
        "flixbus",
        odbl(),
        "https://gtfs.gis.flix.tech/gtfs_generic_eu.zip",
        vec![rt("https://rt.flix.baguette.pirnet.si/rt.pb")],
    );
    flixbus.exclude_scheduled = ExcludeScheduled::Always;
    flixbus.mode = Mode::NoTu;
    flixbus.gtfs.ignore_blocks = true;
    flixbus.get_network_ref = constant("FLIXBUS");
    flixbus.get_destination = Some(last_served_stop_name());
    no_vehicle_ref(&mut flixbus);
    flixbus.is_valid_journey = Some(Box::new(|journey| journey.line.is_some()));

    Configuration { id: "macron-bus", compute_delay_ms: 60_000, sources: vec![flixbus] }
}
