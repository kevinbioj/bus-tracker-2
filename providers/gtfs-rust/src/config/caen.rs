use super::shared::{constant, id_vehicle_ref};
use super::{Configuration, ExcludeScheduled, Mode, RealtimeResource, SourceOptions};
use crate::util::js::parse_int;

pub fn configuration() -> Configuration {
    let mut caen = SourceOptions::new(
        "caen",
        "https://data.twisto.fr/api/v2/catalog/datasets/fichier-gtfs-du-reseau-twisto/alternative_exports/gtfs_twisto_zip",
    );
    caen.realtime_resources = vec![RealtimeResource::new("https://gtfs.bus-tracker.fr/gtfs-rt/caen/")];
    caen.gtfs.always_compute_shape_dist_traveled = true;
    caen.exclude_scheduled = ExcludeScheduled::When(Box::new(|_, route| {
        let line = parse_int(&route.name);
        if line == 42.0 {
            return false;
        }
        line.is_nan() || line < 100.0
    }));
    caen.mode = Mode::NoTu;
    caen.get_network_ref = constant("TWISTO");
    id_vehicle_ref(&mut caen);

    Configuration {
        id: "caen",
        compute_delay_ms: 10_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![caen],
    }
}
