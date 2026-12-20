use super::shared::{constant, label_vehicle_ref, licence_ouverte_2, rt, source};
use super::{Configuration, ExcludeScheduled, Mode};

pub fn configuration() -> Configuration {
    let mut lemans = source(
        "lemans",
        licence_ouverte_2(),
        "https://eur.mecatran.com/utw/ws/gtfsfeed/static/lemans?apiKey=73334a124f3a1654141d6979113106450f291d15&type=gtfs_setram_urbsco",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/setram-lemans-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/setram-lemans-gtfs-rt-vehicle-position"),
            rt("https://pysae.com/api/v2/groups/setram/gtfs-rt"),
        ],
    );
    lemans.exclude_scheduled = ExcludeScheduled::Always;
    lemans.mode = Mode::NoTu;
    lemans.get_network_ref = constant("SETRAM");
    label_vehicle_ref(&mut lemans);

    Configuration { id: "lemans", compute_delay_ms: 30_000, sources: vec![lemans] }
}
