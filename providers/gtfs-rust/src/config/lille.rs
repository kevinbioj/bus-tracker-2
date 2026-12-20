use regex::Regex;

use super::shared::{constant, licence_ouverte_2};
use super::{Configuration, ExcludeScheduled, RealtimeResource, SourceOptions};

pub fn configuration() -> Configuration {
    let mut lille = SourceOptions::new("lille", "https://gtfs.bus-tracker.fr/ilevia.zip");
    lille.license = licence_ouverte_2();
    lille.realtime_resources =
        vec![RealtimeResource::new("https://proxy.transport.data.gouv.fr/resource/ilevia-lille-gtfs-rt")];
    lille.append_trip_update_information = true;
    let pattern = Regex::new(r"[0-9]{2}R").unwrap();
    lille.exclude_scheduled = ExcludeScheduled::When(Box::new(move |_, route| pattern.is_match(&route.id)));
    lille.get_network_ref = constant("ILLEVIA");

    Configuration {
        id: "lille",
        compute_delay_ms: 15_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![lille],
    }
}
