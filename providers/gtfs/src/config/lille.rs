use regex::Regex;

use super::shared::{constant, licence_ouverte_2, rt, source};
use super::{Configuration, ExcludeScheduled};

pub fn configuration() -> Configuration {
    let mut lille = source(
        "lille",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/059-ilevia.zip",
        vec![rt("https://proxy.transport.data.gouv.fr/resource/ilevia-lille-gtfs-rt")],
    );
    lille.append_trip_update_information = true;
    let pattern = Regex::new(r"[0-9]{2}R").unwrap();
    lille.exclude_scheduled = ExcludeScheduled::When(Box::new(move |route| pattern.is_match(&route.id)));
    lille.get_network_ref = constant("ILLEVIA");

    Configuration { id: "lille", compute_delay_ms: 15_000, sources: vec![lille] }
}
