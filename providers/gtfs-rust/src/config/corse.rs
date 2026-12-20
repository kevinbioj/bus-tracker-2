use super::shared::{configuration, constant, label_vehicle_ref, licence_ouverte_2, named, pysae, rt, source};
use super::{Configuration, ExcludeScheduled, Mode};

pub fn load() -> Configuration {
    let mut sud = source(
        "interurbain-sud",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/fe20cb23-34b8-4965-acf7-1b28bf966891",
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
