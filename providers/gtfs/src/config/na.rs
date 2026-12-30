use std::collections::HashMap;

use regex::Regex;

use super::feeds::tdg_proxy;
use super::shared::{
    constant, id_vehicle_ref, label_or_headsign, label_or_last_served_stop_name, label_vehicle_ref,
    last_served_stop_name, licence_ouverte_2, no_vehicle_ref, odbl, pysae, rt, rt_polled, source,
    split_nth_or_undefined, zenbus,
};
use super::{Configuration, ExcludeScheduled, JourneyVehicleHook, Mode, SourceOptions};
use crate::util::js::{js_slice, nth_index_of};
use crate::util::time::now_ms;

const D30_VEHICLES: &[(&str, &str)] = &[
    ("4861307275706368", "166033"),
    ("4805196849872896", "196030"),
    ("4874152314929152", "256001"),
    ("4810821377982464", "256002"),
];

const RRTL_NETWORKS: &[(&str, &str)] = &[
    ("10", "COURALIN"),
    ("11", "VITENVILLE"),
    ("12", "ZEN-EN-BUS"),
    ("13", "MAREMNE-ADOUR"),
    ("14", "NA-40"),
    ("16", "BISCAROSSE"),
    ("17", "COTE-LANDES"),
    ("18", "TARUSATE"),
    ("31", "MAREMNE-ADOUR"),
    ("32", "NA-40"),
    ("34", "BISCAROSSE"),
];

const RRTL_AGEN_VILLENEUVE_ROUTE: &str = "1848";

fn rrtl_network(agency: &str) -> Option<&'static str> {
    RRTL_NETWORKS.iter().find(|(id, _)| *id == agency).map(|(_, network)| *network)
}

const PIGMA: &str = "https://www.pigma.org/public/opendata/nouvelle_aquitaine_mobilites/publication";

fn headsign_town_or_last_served_stop_name() -> JourneyVehicleHook {
    let details = Regex::new(r"(?i)\s*\([^)]*\)|\s+par\s.*$").unwrap();
    Box::new(move |journey, _| {
        let journey = journey?;
        let headsign = details.replace_all(journey.headsign().unwrap_or_default(), "");
        match headsign.rsplit_once(" - ") {
            Some((_, town)) => Some(town.trim().to_owned()),
            None => journey.last_served_stop_name(),
        }
    })
}

fn cars_regionaux(id: &'static str, department: &str, network_ref: &'static str) -> SourceOptions {
    let mut source = source(id, odbl(), &format!("{PIGMA}/{department}-aggregated-gtfs.zip"), vec![]);
    source.get_network_ref = constant(network_ref);
    source.get_destination = Some(last_served_stop_name());
    source
}

pub fn configuration() -> Configuration {
    let vehicles: HashMap<&'static str, &'static str> = D30_VEHICLES.iter().copied().collect();
    let mut d30 = zenbus("30direct-bordeaux", "bordeaux-navettes-aeroport", Some(vehicles), odbl());
    d30.map_vehicle_position = Some(Box::new(|vehicle, _| {
        let timestamp = vehicle.timestamp.unwrap_or(0) as i64;
        ((now_ms() - timestamp * 1000) as f64 / 60_000.0 < 60.0).then_some(vehicle)
    }));
    d30.get_network_ref = constant("30D-BORDEAUX");
    d30.get_destination = Some(last_served_stop_name());

    let mut agen = pysae("agen", "agen", licence_ouverte_2());
    agen.get_network_ref = constant("TEMPOBUS");
    agen.get_destination = Some(last_served_stop_name());

    let mut angouleme = source(
        "angouleme",
        odbl(),
        "https://www.data.gouv.fr/api/1/datasets/r/021fd4a3-ba9a-4d78-aa65-71d4d289f389",
        vec![rt(&tdg_proxy("mobius-angouleme"))],
    );
    angouleme.gtfs.always_compute_shape_dist_traveled = true;
    angouleme.exclude_scheduled = ExcludeScheduled::Always;
    angouleme.get_network_ref = constant("ANGOULEME");
    label_vehicle_ref(&mut angouleme);
    angouleme.is_valid_journey = Some(Box::new(|journey| journey.vehicle_ref.is_some()));

    const TXIKTXAK_KEY: &str = "0f64273f070b7d4621002040646e180d374e5373";
    let mut basque = source(
        "basque-adour",
        odbl(),
        &format!("https://app.mecatran.com/utw/ws/gtfsfeed/static/txiktxak?apiKey={TXIKTXAK_KEY}"),
        vec![
            rt(&format!("https://app.mecatran.com/utw/ws/gtfsfeed/realtime/txiktxak?apiKey={TXIKTXAK_KEY}")),
            rt_polled(
                &format!("https://app.mecatran.com/utw/ws/gtfsfeed/alerts/txiktxak?apiKey={TXIKTXAK_KEY}"),
                120_000,
            ),
        ],
    );
    basque.exclude_scheduled = ExcludeScheduled::Always;
    basque.get_network_ref = constant("TXIKTXAK");
    no_vehicle_ref(&mut basque);
    basque.get_ahead_time = Some(Box::new(|_| 120.0));

    let mut calibus = pysae("calibus", "calibus", None);
    calibus.exclude_scheduled = ExcludeScheduled::Never;
    calibus.gtfs.always_compute_shape_dist_traveled = true;
    calibus.get_network_ref = constant("CALIBUS");

    let mut la_rochelle = source("la-rochelle", odbl(), &format!("{PIGMA}/ca_la_rochelle-aggregated-gtfs.zip"), vec![]);
    la_rochelle.exclude_scheduled = ExcludeScheduled::Always;
    la_rochelle.mode = Mode::NoTu;
    la_rochelle.get_network_ref = constant("YELO");
    id_vehicle_ref(&mut la_rochelle);
    la_rochelle.get_destination = Some(label_or_last_served_stop_name());
    la_rochelle.map_line_ref =
        Some(Box::new(|line_ref| js_slice(line_ref, nth_index_of(line_ref, ":", 2) + 1, None).to_owned()));
    la_rochelle.map_stop_ref =
        Some(Box::new(|stop_ref| js_slice(stop_ref, nth_index_of(stop_ref, ":", 3) + 1, None).to_owned()));

    let mut limoges = source(
        "limoges",
        odbl(),
        &format!("{PIGMA}/ca_limoges_metropole-aggregated-gtfs.zip"),
        vec![rt("https://gtfs.bus-tracker.fr/gtfs-rt/limoges/trip-updates")],
    );
    limoges.get_network_ref = constant("LIMOGES");
    limoges.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, ":", 2)));
    limoges.map_stop_ref = Some(Box::new(|stop_ref| split_nth_or_undefined(stop_ref, ":", 2)));
    limoges.map_trip_ref = Some(Box::new(|trip_ref| split_nth_or_undefined(trip_ref, ":", 2)));

    let charente = cars_regionaux("na-16", "charente", "NA-16");
    let creuse = cars_regionaux("na-23", "creuse", "NA-23");
    let dordogne = cars_regionaux("na-24", "dordogne", "NA-24");
    let mut gironde = cars_regionaux("na-33", "gironde", "NA-33");
    gironde.get_destination = Some(headsign_town_or_last_served_stop_name());
    let mut lot_et_garonne = cars_regionaux("na-47", "lot_et_garonne", "NA-47");
    lot_et_garonne.get_destination = Some(headsign_town_or_last_served_stop_name());
    let vienne = cars_regionaux("na-86", "vienne", "NA-86");
    let haute_vienne = cars_regionaux("na-87", "haute_vienne", "NA-87");

    let mut correze = pysae("na-19-transdevlr19", "transdev-lignes-regulieres-correze", odbl());
    correze.get_network_ref = constant("NA-19");

    let mut na79 = pysae("na-79", "deux-sevres", odbl());
    na79.get_ahead_time = Some(Box::new(|_| 300.0));
    na79.get_network_ref = constant("NA-79");
    na79.get_destination = Some(last_served_stop_name());

    let mut niort = source("niort", odbl(), &format!("{PIGMA}/ca_du_niortais-aggregated-gtfs.zip"), vec![]);
    niort.exclude_scheduled = ExcludeScheduled::Always;
    niort.mode = Mode::NoTu;
    niort.get_network_ref = constant("NIORT");
    id_vehicle_ref(&mut niort);
    niort.get_destination = Some(label_or_headsign());
    niort.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, ":", 2)));

    let mut niort_int = pysae("niort-int", "tanlib", None);
    niort_int.get_network_ref = constant("NIORT");
    niort_int.map_line_ref = Some(Box::new(|line_ref| format!("INT-{line_ref}")));

    let mut poitiers = source(
        "poitiers",
        odbl(),
        "https://data.grandpoitiers.fr/data-fair/api/v1/datasets/offre-de-transport-du-reseau-vitalis/metadata-attachments/gtfs.zip",
        vec![rt(
            "https://data.grandpoitiers.fr/data-fair/api/v1/datasets/offre-de-transport-du-reseau-vitalis/metadata-attachments/poitiers.pbf",
        )],
    );
    poitiers.get_network_ref = constant("VITALIS");

    let mut respire = zenbus("respire", "iledere75923021", None, odbl());
    respire.exclude_scheduled = ExcludeScheduled::Never;
    respire.get_network_ref = constant("RESPIRE");
    respire.get_destination = Some(last_served_stop_name());

    let mut rrtl = source(
        "rrtl",
        None,
        "https://gtfs-rt.infra-hubup.fr/rrtl/current/gtfs",
        vec![rt("https://gtfs-rt.infra-hubup.fr/rrtl/realtime")],
    );
    rrtl.gtfs.filter_trips =
        Some(Box::new(|view| rrtl_network(view.agency_id).is_some() && &*view.route.id != RRTL_AGEN_VILLENEUVE_ROUTE));
    rrtl.mode = Mode::NoTu;
    rrtl.get_network_ref =
        Box::new(|journey, _, _| journey.and_then(|journey| rrtl_network(journey.agency_id())).map(str::to_owned));
    label_vehicle_ref(&mut rrtl);
    rrtl.get_destination = Some(last_served_stop_name());

    let mut saintes = zenbus("saintes", "buss-cdasaintes", None, odbl());
    saintes.get_network_ref = constant("SAINTES");

    Configuration {
        id: "na",
        compute_delay_ms: 30_000,
        sources: vec![
            d30,
            agen,
            angouleme,
            basque,
            calibus,
            la_rochelle,
            limoges,
            charente,
            creuse,
            dordogne,
            gironde,
            lot_et_garonne,
            vienne,
            haute_vienne,
            correze,
            na79,
            niort,
            niort_int,
            poitiers,
            respire,
            rrtl,
            saintes,
        ],
    }
}
