use super::shared::{constant, label_vehicle_ref, licence_ouverte_2};
use super::{Configuration, ExcludeScheduled, Mode, RealtimeResource, SourceOptions};

pub fn configuration() -> Configuration {
    let mut lemans = SourceOptions::new(
        "lemans",
        "https://eur.mecatran.com/utw/ws/gtfsfeed/static/lemans?apiKey=73334a124f3a1654141d6979113106450f291d15&type=gtfs_setram_urbsco",
    );
    lemans.license = licence_ouverte_2();
    lemans.realtime_resources = vec![
        RealtimeResource::new("https://proxy.transport.data.gouv.fr/resource/setram-lemans-gtfs-rt-trip-update"),
        RealtimeResource::new("https://proxy.transport.data.gouv.fr/resource/setram-lemans-gtfs-rt-vehicle-position"),
        RealtimeResource::new("https://pysae.com/api/v2/groups/setram/gtfs-rt"),
    ];
    lemans.exclude_scheduled = ExcludeScheduled::Always;
    lemans.mode = Mode::NoTu;
    lemans.get_network_ref = constant("SETRAM");
    label_vehicle_ref(&mut lemans);

    Configuration {
        id: "lemans",
        compute_delay_ms: 30_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![lemans],
    }
}
