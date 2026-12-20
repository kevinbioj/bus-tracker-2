use super::shared::{
    after_last, configuration, constant, id_vehicle_ref, label_or_headsign, label_vehicle_ref, last_served_stop_name,
    last_served_stop_name_or_headsign, licence_ouverte_2, named, odbl, pysae, rt, rt_polled, source,
};
use super::{Configuration, ExcludeScheduled, Mode, SourceOptions};
use crate::util::js::{js_number, number_to_string};

const TDG_TOKEN: &str = "KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY";

fn remi(id: &'static str, group: &str, network: &'static str) -> SourceOptions {
    let mut source = named(pysae(id, group), odbl());
    source.exclude_scheduled = ExcludeScheduled::Never;
    source.get_network_ref = constant(network);
    source.get_vehicle_ref = Some(Box::new(|vehicle, _| {
        let number = vehicle.and_then(|vehicle| vehicle.label.as_deref()).map(js_number).unwrap_or(f64::NAN);
        if number == 0.0 || number.is_nan() { None } else { Some(number_to_string(number)) }
    }));
    source
}

fn gtfs_rt_pair(network: &str) -> Vec<super::RealtimeResource> {
    vec![
        rt(&format!("https://gtfs.bus-tracker.fr/gtfs-rt/{network}/trip-updates")),
        rt(&format!("https://gtfs.bus-tracker.fr/gtfs-rt/{network}/vehicle-positions")),
    ]
}

pub fn load() -> Configuration {
    const BLOIS_KEY: &str = "7a0d1031460836674e76041e7a78011813347f04";
    let mut blois = source(
        "blois",
        odbl(),
        "https://fr.ftp.opendatasoft.com/centrevaldeloire/OKINAGTFS/GTFS_AO/BLOIS.zip",
        vec![
            rt(&format!("https://app.mecatran.com/utw/ws/gtfsfeed/realtime/blois?apiKey={BLOIS_KEY}")),
            rt(&format!("https://app.mecatran.com/utw/ws/gtfsfeed/vehicles/blois?apiKey={BLOIS_KEY}")),
        ],
    );
    blois.exclude_scheduled = ExcludeScheduled::Always;
    blois.mode = Mode::NoTu;
    blois.get_network_ref = constant("AZALYS");
    label_vehicle_ref(&mut blois);
    blois.get_destination = Some(last_served_stop_name());

    let mut bourges = source(
        "bourges",
        odbl(),
        "https://gtfs.bus-tracker.fr/bourges-agglobus.zip",
        vec![
            rt(&format!(
                "https://proxy.transport.data.gouv.fr/resource/agglobus-bourges-gtfs-rt-trip-update?token={TDG_TOKEN}"
            )),
            rt_polled(
                &format!(
                    "https://proxy.transport.data.gouv.fr/resource/agglobus-bourges-gtfs-rt-alerts?token={TDG_TOKEN}"
                ),
                120_000,
            ),
        ],
    );
    bourges.get_network_ref = constant("BOURGES");

    const CHARTRES: &str = "https://navineo.filibus.sae-chartres.ovh:4435/ProfilGtfsRt2_0RSProducer-FILIBUS";
    let mut chartres = source(
        "chartres",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/8d4c3e5c-1702-4649-b47a-b16c6016dcc6",
        vec![
            rt(&format!("{CHARTRES}/VehiclePosition.pb")),
            rt(&format!("{CHARTRES}/TripUpdate.pb")),
            rt(&format!("{CHARTRES}/Alert.pb")),
        ],
    );
    chartres.mode = Mode::NoTu;
    chartres.get_network_ref = constant("CHARTRES");
    chartres.get_destination = Some(last_served_stop_name_or_headsign());

    let mut chateauroux = source(
        "chateauroux",
        licence_ouverte_2(),
        "https://data.chateauroux-metropole.fr/api/v2/catalog/datasets/reseau-de-bus-urbain_horizon/alternative_exports/gtfs_20260901_zip",
        gtfs_rt_pair("chateauroux"),
    );
    chateauroux.exclude_scheduled = ExcludeScheduled::Always;
    chateauroux.mode = Mode::NoTu;
    chateauroux.get_network_ref = constant("CHATEAUROUX");
    id_vehicle_ref(&mut chateauroux);
    chateauroux.get_destination = Some(label_or_headsign());

    let mut dreux = source(
        "dreux",
        odbl(),
        "https://fr.ftp.opendatasoft.com/centrevaldeloire/OKINAGTFS/GTFS_AO/DREUX.zip",
        gtfs_rt_pair("dreux"),
    );
    dreux.exclude_scheduled = ExcludeScheduled::Always;
    dreux.mode = Mode::NoTu;
    dreux.get_network_ref = constant("LINEAD");
    id_vehicle_ref(&mut dreux);
    dreux.get_destination = Some(label_or_headsign());

    let mut montargis = source(
        "montargis",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/39240e80-d3f4-4702-ba93-520fae414649",
        gtfs_rt_pair("amelys"),
    );
    montargis.exclude_scheduled = ExcludeScheduled::Always;
    montargis.mode = Mode::NoTu;
    montargis.get_network_ref = constant("MONTARGIS");
    id_vehicle_ref(&mut montargis);
    montargis.get_destination = Some(label_or_headsign());

    let mut orleans = source(
        "orleans",
        licence_ouverte_2(),
        "https://chouette.enroute.mobi/api/v1/datas/keolis_orleans.gtfs.zip",
        vec![
            rt("https://ara-api.enroute.mobi/tao/gtfs/trip-updates"),
            rt("https://ara-api.enroute.mobi/tao/gtfs/vehicle-positions"),
        ],
    );
    orleans.mode = Mode::NoTu;
    orleans.exclude_scheduled = ExcludeScheduled::Always;
    orleans.get_network_ref = constant("TAO");
    orleans.map_line_ref =
        Some(Box::new(|line_ref| crate::util::js::js_slice(line_ref, "ORLEANS:Line:".len() as i64, None).to_owned()));
    orleans.map_stop_ref = Some(Box::new(|stop_ref| {
        crate::util::js::js_slice(stop_ref, "ORLEANS:StopArea:".len() as i64, None).to_owned()
    }));
    let pattern = regex::Regex::new(r"(ORLEANS|chouette):VehicleJourney:").unwrap();
    orleans.map_trip_ref = Some(Box::new(move |trip_ref| pattern.replace(trip_ref, "").into_owned()));
    orleans.map_vehicle_position = Some(Box::new(|mut vehicle, _| {
        vehicle.current_stop_sequence = None;
        vehicle.stop_id = None;
        Some(vehicle)
    }));

    let remi28 = remi("remi-28", "eure-et-loir-mobilite", "REMI-28");
    let remi37 = remi("remi-37", "remi-37", "REMI-37");
    let remi41 = remi("remi-41", "remi-41", "REMI-41");
    let remi45 = remi("remi-45", "remi-45", "REMI-45");

    let mut tours = source(
        "tours",
        licence_ouverte_2(),
        "https://data.tours-metropole.fr/api/v2/catalog/datasets/horaires-temps-reel-gtfsrt-reseau-filbleu-tmvl/alternative_exports/filbleu_gtfszip",
        vec![
            rt("https://data.filbleu.fr/ws-tr/gtfs-rt/opendata/trip-updates"),
            rt("https://data.filbleu.fr/ws-tr/gtfs-rt/opendata/vehicle-positions"),
            rt_polled("https://data.filbleu.fr/ws-tr/gtfs-rt/opendata/service-alerts", 120_000),
        ],
    );
    tours.mode = Mode::NoTu;
    tours.exclude_scheduled = ExcludeScheduled::Always;
    tours.get_network_ref = constant("FILBLEU");
    tours.map_line_ref = Some(Box::new(|line_ref| after_last(line_ref, ":")));
    tours.map_stop_ref = Some(Box::new(|stop_ref| after_last(stop_ref, ":")));

    let mut vendome = named(pysae("vendome", "vendome"), licence_ouverte_2());
    vendome.get_network_ref = constant("MOVE");

    let mut vierzon = source(
        "vierzon",
        odbl(),
        "https://www.data.gouv.fr/fr/datasets/r/87091347-c7fa-4e63-8fb5-005891ece43b",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/le-vib-vierzon-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/le-vib-vierzon-gtfs-rt-vehicle-position"),
            rt_polled("https://proxy.transport.data.gouv.fr/resource/le-vib-vierzon-gtfs-rt-alerts", 120_000),
        ],
    );
    vierzon.exclude_scheduled = ExcludeScheduled::Always;
    vierzon.mode = Mode::NoTu;
    vierzon.get_network_ref = constant("LEVIB");
    label_vehicle_ref(&mut vierzon);

    configuration(
        "cvl",
        20_000,
        vec![
            blois,
            bourges,
            chartres,
            chateauroux,
            dreux,
            montargis,
            orleans,
            remi28,
            remi37,
            remi41,
            remi45,
            tours,
            vendome,
            vierzon,
        ],
    )
}
