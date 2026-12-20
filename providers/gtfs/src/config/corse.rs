use super::shared::{constant, label_vehicle_ref, licence_ouverte_2, pysae, rt, source};
use super::{Configuration, ExcludeScheduled, Mode};

pub fn configuration() -> Configuration {
    let mut sud = source(
        "interurbain-sud",
        licence_ouverte_2(),
        "https://transport-data-gouv-fr-resource-history-prod.cellar-c2.services.clever-cloud.com/83200/83200.20260707.131624.006772.zip",
        vec![
            rt("https://ctc.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/CTC-2298-2048-0876/bin"),
            rt("https://ctc.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/CTC-2298-2048-0876/bin"),
        ],
    );
    sud.exclude_scheduled = ExcludeScheduled::Always;
    sud.mode = Mode::NoTu;
    sud.get_network_ref = constant("VIA-STRADA");
    label_vehicle_ref(&mut sud);

    let mut porto_vecchio = pysae("porto-vecchio", "porto-vecchio", licence_ouverte_2());
    porto_vecchio.get_network_ref = constant("A-CITADINA");

    Configuration { id: "corse", compute_delay_ms: 30_000, sources: vec![sud, porto_vecchio] }
}
