use super::feeds::{tdg_proxy, tdg_resource};
use super::shared::{
    after_first, constant, last_served_stop_name, licence_ouverte_2, odbl, pysae, rt, rt_polled, source,
    split_nth_or_undefined, strip_alert_prefixes,
};
use super::{Configuration, ExcludeScheduled, Mode};

const FLUO_AGENCIES: &[(&str, &str)] = &[
    ("ARDENNES", "FLUO-08"),
    ("AUBE", "FLUO-10"),
    ("C51", "FLUO-51"),
    ("C52", "FLUO-52"),
    ("TED", "FLUO-54"),
    ("RITM", "FLUO-55"),
    ("TIM", "FLUO-57"),
    ("CG67", "FLUO-67"),
    ("LIVO", "FLUO-88"),
];

fn fluo_network(agency: &str) -> Option<&'static str> {
    FLUO_AGENCIES.iter().find(|(id, _)| *id == agency).map(|(_, network)| *network)
}

pub fn configuration() -> Configuration {
    let mut ardenne =
        source("ardenne", licence_ouverte_2(), &tdg_resource(80451), vec![rt(&tdg_proxy("fluo-tac-ardenne-gtfs-rt"))]);
    ardenne.get_network_ref = constant("ARDENNE");

    let mut chalons = source(
        "chalons-en-champagne",
        licence_ouverte_2(),
        &tdg_resource(80457),
        vec![rt(&tdg_proxy("fluo-sitac-chalons-gtfs-rt-trip-update"))],
    );
    chalons.gtfs.filter_trips = Some(Box::new(|view| &*view.route.id != "Flex"));
    chalons.get_network_ref = constant("CHALONS-EN-CHAMPAGNE");

    let mut epinal = source(
        "epinal",
        licence_ouverte_2(),
        &tdg_resource(80461),
        vec![rt(&tdg_proxy("fluo-imagine-epinal-gtfs-rt-trip-update"))],
    );
    epinal.gtfs.always_compute_shape_dist_traveled = true;
    epinal.get_network_ref = constant("EPINAL");

    let mut fluo =
        source("fluo", licence_ouverte_2(), "https://tsi.grandest2.cityway.fr/ftp/opendata/FLUO.gtfs.zip", vec![]);
    fluo.gtfs.filter_trips = Some(Box::new(|view| fluo_network(view.agency_id).is_some()));
    fluo.get_network_ref = Box::new(|journey, _, _| fluo_network(journey?.agency_id()).map(str::to_owned));
    fluo.get_destination = Some(last_served_stop_name());
    fluo.map_line_ref = Some(Box::new(|line_ref| after_first(line_ref, ":")));

    let mut fluo68 = pysae("fluo68", "fluo68-transdev", None);
    fluo68.get_network_ref = constant("FLUO-68");
    let mut luneville = pysae("luneville", "luneo", odbl());
    luneville.get_network_ref = constant("LUNEO");
    let mut thionville = pysae("thionville", "smitu", licence_ouverte_2());
    thionville.get_network_ref = constant("CITELINE");

    let mut metz = source(
        "metz",
        licence_ouverte_2(),
        "https://data.lemet.fr/documents/LEMET-gtfs.zip",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/lemet-metz-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/lemet-metz-gtfs-rt-vehicle-position"),
        ],
    );
    metz.exclude_scheduled = ExcludeScheduled::Always;
    metz.mode = Mode::NoTu;
    metz.get_network_ref = constant("LEMET");

    let mut nancy = source(
        "nancy",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/054-stan.zip",
        vec![rt(&tdg_proxy("fluo-stan-nancy-gtfs-rt-trip-update"))],
    );
    nancy.get_network_ref = constant("STAN");

    let mut nancy_sub = source(
        "nancy-sub",
        licence_ouverte_2(),
        &tdg_resource(80431),
        vec![rt(&tdg_proxy("fluo-sub-nancy-gtfs-rt-trip-update"))],
    );
    nancy_sub.gtfs.always_compute_shape_dist_traveled = true;
    nancy_sub.get_network_ref = constant("NANCY-SUB");

    let mut reims = source(
        "reims",
        licence_ouverte_2(),
        "https://www.datagrandest.fr/metadata/fluo-grand-est/FR-200052264-T0031-0000/fluo-grand-est-rei-gtfs.zip",
        vec![rt("https://proxy.transport.data.gouv.fr/resource/fluo-citura-reims-gtfs-rt")],
    );
    reims.gtfs.filter_trips =
        Some(Box::new(|view| !["23", "C", "E1", "E2", "E3", "E4", "E5", "E6", "E7"].contains(&&*view.route.id)));
    reims.exclude_scheduled = ExcludeScheduled::Always;
    reims.get_network_ref = constant("GRM");

    let mut reims_express = pysae("reims-express", "transdev-4k4N", None);
    reims_express.get_network_ref = constant("GRM");
    reims_express.get_vehicle_ref = Some(Box::new(|vehicle, _| {
        let label = vehicle?.label.as_deref()?;
        if label == "newVehicle" { None } else { Some(label.to_owned()) }
    }));

    let mut saint_dizier = source("saint-dizier", licence_ouverte_2(), &tdg_resource(80477), vec![]);
    saint_dizier.get_network_ref = constant("SAINT-DIZIER");

    let mut solea = source(
        "solea",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/068-solea.zip",
        vec![
            rt(&tdg_proxy("solea-mulhouse-gtfs-rt")),
            rt_polled(&tdg_proxy("solea-mulhouse-gtfs-rt-service-alert"), 120_000),
        ],
    );
    solea.exclude_scheduled = ExcludeScheduled::When(Box::new(|route| &*route.id == "93"));
    solea.get_network_ref = constant("SOLEA");
    solea.map_alert = Some(strip_alert_prefixes("SITRAM:Line:", "SITRAM:StopPoint:"));

    let mut strasbourg = source(
        "strasbourg",
        None,
        "https://gtfs.bus-tracker.fr/067-cts.zip",
        vec![rt("https://gtfs.bus-tracker.fr/gtfs-rt/cts/trip-updates")],
    );
    strasbourg.exclude_scheduled = ExcludeScheduled::Always;
    strasbourg.get_network_ref = constant("CTS");
    strasbourg.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 0)));

    let mut toul = source(
        "toul",
        licence_ouverte_2(),
        &tdg_resource(80463),
        vec![rt(&tdg_proxy("fluo-colibri-terres-touloises-gtfs-rt-trip-update"))],
    );
    toul.get_network_ref = constant("TOUL");

    let mut troyes = source(
        "troyes",
        odbl(),
        "https://www.data.gouv.fr/fr/datasets/r/764e07f3-4297-44ac-810e-f3db295dbef6",
        vec![
            rt("https://transport.data.gouv.fr/resources/81544/download"),
            rt("https://transport.data.gouv.fr/resources/81543/download"),
        ],
    );
    troyes.mode = Mode::NoTu;
    troyes.exclude_scheduled = ExcludeScheduled::Always;
    troyes.get_network_ref = constant("TCAT");

    Configuration {
        id: "ge",
        compute_delay_ms: 30_000,
        sources: vec![
            ardenne,
            chalons,
            epinal,
            fluo,
            fluo68,
            luneville,
            thionville,
            metz,
            nancy,
            nancy_sub,
            reims,
            reims_express,
            saint_dizier,
            solea,
            strasbourg,
            toul,
            troyes,
        ],
    }
}
