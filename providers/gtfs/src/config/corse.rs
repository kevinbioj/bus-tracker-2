use super::shared::{configuration, constant, label_vehicle_ref, licence_ouverte_2, named, pysae, rt, source};
use super::{Configuration, ExcludeScheduled, Mode};

pub fn load() -> Configuration {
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

    let mut porto_vecchio = named(pysae("porto-vecchio", "porto-vecchio"), licence_ouverte_2());
    porto_vecchio.get_network_ref = constant("A-CITADINA");

    configuration("corse", 30_000, vec![sud, porto_vecchio])
}
