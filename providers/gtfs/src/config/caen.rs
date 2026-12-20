use super::shared::{constant, id_vehicle_ref, rt, source};
use super::{Configuration, ExcludeScheduled, Mode};
use crate::util::js::parse_int;

pub fn configuration() -> Configuration {
    let mut caen = source(
        "caen",
        None,
        "https://gtfs.bus-tracker.fr/twisto-20261218.zip",
        vec![rt("https://gtfs.bus-tracker.fr/gtfs-rt/caen/")],
    );
    caen.gtfs.always_compute_shape_dist_traveled = true;
    caen.exclude_scheduled = ExcludeScheduled::When(Box::new(|route| {
        let line = parse_int(&route.name);
        if line == 42.0 {
            return false;
        }
        line.is_nan() || line < 100.0
    }));
    caen.mode = Mode::NoTu;
    caen.get_network_ref = constant("TWISTO");
    id_vehicle_ref(&mut caen);

    Configuration { id: "caen", compute_delay_ms: 10_000, sources: vec![caen] }
}
