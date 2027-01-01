use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use super::feeds::bus_tracker_gtfs_rt;
use super::shared::{
    cityway, constant, detach_hubup_service_trips, env, env_key, env_or_undefined, id_vehicle_ref, label_or_headsign,
    label_vehicle_ref, last_served_stop_name, last_served_stop_name_or_headsign, last_stop_name, licence_ouverte_2,
    netex_line_ref, netex_stop_ref, netex_trip_ref, odbl, pad_start, pysae, rt, rt_polled, source, zenbus,
};
use super::{Configuration, ExcludeScheduled, Mode, PassedCallDetection, SourceOptions};
use crate::http::Auth;
use crate::journeys::journey::CallStatus;
use crate::static_gtfs::Stop;
use crate::util::js::{js_number, js_slice, nth_index_of};
use crate::util::time::now_ms;

fn netex_refs(source: &mut SourceOptions) {
    source.map_line_ref = Some(Box::new(netex_line_ref));
    source.map_stop_ref = Some(Box::new(netex_stop_ref));
    source.map_trip_ref = Some(Box::new(netex_trip_ref));
}

fn netex_ids(source: &mut SourceOptions) {
    source.gtfs.map_route_id =
        Some(Box::new(|id| js_slice(id, nth_index_of(id, ":", 2) + 1, Some(nth_index_of(id, ":", 3))).to_owned()));
    source.gtfs.map_trip_id =
        Some(Box::new(|id| js_slice(id, nth_index_of(id, ":", 2) + 1, Some(nth_index_of(id, ":", 3))).to_owned()));
    source.gtfs.map_stop_id =
        Some(Box::new(|id| js_slice(id, nth_index_of(id, ":", 3) + 1, Some(nth_index_of(id, ":", 4))).to_owned()));
}

fn private_auth() -> Option<Auth> {
    Some(Auth::Basic { username: env("GTFS_PRIVATE_AUTH_USERNAME"), password: env("GTFS_PRIVATE_AUTH_PASSWORD") })
}

fn atm(kind: &str, provider: &str) -> String {
    format!("https://api.atm.cityway.fr/dataflow/{kind}/download?provider={provider}&dataFormat=GTFS-RT")
}

fn atm_alerts(provider: &str) -> String {
    format!(
        "https://api.atm.cityway.fr/dataflow/info-transport/download?provider={provider}&dataFormat=GTFS-RT&dataProfil=OPENDATA"
    )
}

fn atm_static(provider: &str) -> String {
    format!("https://api.atm.cityway.fr/dataflow/offre-tc/download?provider={provider}&dataFormat=GTFS")
}

#[derive(Clone, Copy)]
struct SemoPosition {
    latitude: f32,
    longitude: f32,
    moved_at: i64,
    seen_at: i64,
}

const DEEPMOB_STOPS: &[(&str, &str, f64, f64)] = &[
    ("18003", "Cité CTA", 49.888527, 1.138145),
    ("18002", "Archelles", 49.882573, 1.141027),
    ("18006", "Gare d'Arques", 49.880917, 1.133751),
    ("18008", "Saint-Julien", 49.881272, 1.129485),
    ("18012", "Place Lombardie", 49.881768, 1.126333),
    ("18016", "Rue du 11 Novembre", 49.886195, 1.123094),
    ("18018", "Rond-Point du Pont", 49.88952, 1.119379),
    ("18014", "Maison Rouge", 49.893518, 1.115705),
    ("18220", "Bel Horizon", 49.896363, 1.11058),
    ("18217", "Cité Petit", 49.898806, 1.105222),
    ("18447", "L'Éolienne", 49.902986, 1.095419),
    ("18222", "Mairie de Rouxmesnil", 49.904603, 1.092942),
    ("18215", "La Cavée", 49.906801, 1.090195),
    ("18225", "Rosendal", 49.910038, 1.085237),
    ("18082", "Saint-Pierre", 49.913661, 1.081603),
    ("18031", "Chanzy", 49.917598, 1.077191),
    ("18030", "Hôtel de Ville", 49.92351, 1.076644),
    ("18256", "Collège Delvincourt", 49.907529, 1.06885),
    ("18246", "Collège Braque", 49.912088, 1.072183),
];

fn map_hours(time: &str) -> String {
    let separator = time.find(':').map(|index| index as i64).unwrap_or(-1);
    let hours = js_number(js_slice(time, 0, Some(separator)));
    if hours < 48.0 {
        return time.to_owned();
    }
    let modulo = crate::util::js::number_to_string(hours % 24.0);
    format!("{}{}", pad_start(&modulo, 2, '0'), js_slice(time, separator, None))
}

pub fn configuration() -> Configuration {
    let prefix_networks: HashMap<&str, &str> =
        [("1", "NOMAD-14"), ("2", "NOMAD-27"), ("3", "NOMAD-50"), ("4", "NOMAD-61"), ("5", "NOMAD-76")].into();
    let line_networks: HashMap<&str, &str> = [
        ("1006979", "NOMAD-27"),
        ("1006959", "NOMAD-27"),
        ("1008217", "NOMAD-61"),
        ("1008229", "NOMAD-61"),
        ("1008231", "NOMAD-61"),
        ("1009747", "NOMAD-61"),
        ("1009928", "NOMAD-61"),
        ("1006919", "NOMAD-76"),
    ]
    .into();

    let mut nomad = source(
        "nomad-car",
        None,
        "https://gtfs.bus-tracker.fr/000-nomad.zip",
        vec![
            rt(&atm("horaire-tc-tr", "NOMAD")),
            rt(&atm("vehicule-tc-tr", "NOMAD")),
            rt("https://gtfs.bus-tracker.fr/gtfs-rt/nomad-geo3d/"),
        ],
    );
    nomad.mode = Mode::NoTu;
    nomad.passed_call_detection = PassedCallDetection::Vehicle;
    nomad.get_ahead_time = Some(Box::new(|_| 300.0));
    nomad.exclude_scheduled = ExcludeScheduled::When(Box::new(|route| &*route.name == "530"));
    nomad.get_network_ref = Box::new(move |journey, _, trip| {
        if let Some(journey) = journey {
            let name = &journey.route().name;
            if !name.is_empty() {
                let first: String =
                    name.encode_utf16().take(1).map(|unit| char::from_u32(unit as u32).unwrap_or('\0')).collect();
                return Some(prefix_networks.get(first.as_str()).copied().unwrap_or("NOMAD").to_owned());
            }
        }
        let route_id = trip
            .and_then(|trip| trip.route_id.clone())
            .or_else(|| journey.map(|journey| journey.route().id.to_string()))?;
        let part = route_id.split(':').nth(2).unwrap_or("undefined");
        Some(line_networks.get(part).copied().unwrap_or("NOMAD").to_owned())
    });
    netex_refs(&mut nomad);
    nomad.map_trip_update =
        Some(Box::new(|trip_update, _| if trip_update.vehicle.is_some() { Some(trip_update) } else { None }));

    let mut lia = source(
        "lia",
        odbl(),
        "https://gtfs.bus-tracker.fr/076-lia.zip",
        vec![rt("https://gtfs.bus-tracker.fr/gtfs-rt/lia/")],
    );
    lia.mode = Mode::NoTu;
    lia.get_ahead_time = Some(Box::new(|_| 60.0));
    lia.exclude_scheduled = ExcludeScheduled::When(Box::new(|route| {
        !["12", "13", "21", "60", "70", "71", "91", "FUNI", "NB"].contains(&&*route.id)
    }));
    lia.get_network_ref = constant("LIA");
    lia.get_destination = Some(Box::new(|journey, _| {
        let journey = journey?;
        let calls = journey.calls();
        match calls.last() {
            Some(last) if last.status == CallStatus::Skipped => {
                calls.iter().rev().find(|call| call.status != CallStatus::Skipped).map(|call| journey.stop_name(call))
            }
            _ => journey.headsign().map(str::to_owned),
        }
    }));
    id_vehicle_ref(&mut lia);

    let mut cap_cotentin = pysae("cap-cotentin", "transdev-cotentin", licence_ouverte_2());
    cap_cotentin.get_network_ref = constant("CAP-COTENTIN");
    cap_cotentin.get_voiture_number = Some(Box::new(|journey, _| {
        let block = journey?.block()?;
        let units: Vec<u16> = block.encode_utf16().collect();
        if units.len() == 4 {
            return Some(block.to_owned());
        }
        let tail = String::from_utf16_lossy(&units[units.len().saturating_sub(2)..]);
        Some(pad_start(&tail, 2, '0'))
    }));
    cap_cotentin.get_destination = Some(Box::new(|journey, _| {
        let journey = journey?;
        Some(journey.last_served_stop_name().unwrap_or_else(|| "Destination inconnue".to_owned()))
    }));

    let mut cherbourg_rennes = pysae("cherbourg-rennes", "lr-cherbourg-rennes", None);
    cherbourg_rennes.get_network_ref = constant("CAP-COTENTIN");

    let semo_positions: Arc<Mutex<HashMap<String, SemoPosition>>> = Arc::new(Mutex::new(HashMap::new()));
    let mut semo = cityway(
        "semo",
        licence_ouverte_2(),
        &atm_static("SEMO"),
        vec![
            rt(&atm("horaire-tc-tr", "SEMO")),
            rt(&atm("vehicule-tc-tr", "SEMO")),
            rt_polled(&atm_alerts("SEMO"), 120_000),
        ],
    );
    semo.gtfs.always_compute_shape_dist_traveled = true;
    let positions = semo_positions.clone();
    semo.map_vehicle_position = Some(Box::new(move |mut vehicle, _| {
        let (Some(position), Some(id)) =
            (vehicle.position.clone(), vehicle.vehicle.as_ref().and_then(|vehicle| vehicle.id.clone()))
        else {
            return Some(vehicle);
        };
        let now = now_ms();
        let now_secs = now.div_euclid(1000);
        let mut positions = positions.lock().unwrap();
        positions.retain(|_, entry| now - entry.seen_at <= 3_600_000);
        let timestamp = vehicle.timestamp.unwrap_or(0) as i64;
        match positions.get_mut(&id) {
            Some(tracked) if tracked.latitude == position.latitude && tracked.longitude == position.longitude => {
                if timestamp > tracked.moved_at {
                    tracked.moved_at = timestamp.min(now_secs);
                }
                tracked.seen_at = now;
                vehicle.timestamp = Some(tracked.moved_at as u64);
            }
            _ => {
                positions.insert(
                    id,
                    SemoPosition {
                        latitude: position.latitude,
                        longitude: position.longitude,
                        moved_at: now_secs,
                        seen_at: now,
                    },
                );
                vehicle.timestamp = Some(now_secs as u64);
            }
        }
        Some(vehicle)
    }));
    semo.get_network_ref = constant("SEMO");
    netex_refs(&mut semo);
    semo.get_destination = Some(last_served_stop_name());

    let mut transurbain = cityway(
        "transurbain",
        licence_ouverte_2(),
        &atm_static("TRANSURBAIN"),
        vec![
            rt(&atm("vehicule-tc-tr", "TRANSURBAIN")),
            rt(&atm("horaire-tc-tr", "TRANSURBAIN")),
            rt_polled(&atm_alerts("TRANSURBAIN"), 120_000),
        ],
    );
    transurbain.mode = Mode::NoTu;
    transurbain.map_vehicle_position = Some(Box::new(|mut vehicle, _| {
        vehicle.stop_id = None;
        Some(vehicle)
    }));
    transurbain.get_network_ref = constant("TRANSURBAIN");
    transurbain.get_vehicle_ref = Some(Box::new(|vehicle, _| Some(pad_start(vehicle?.id.as_deref()?, 2, '0'))));
    netex_refs(&mut transurbain);

    let mut deepmob = cityway(
        "deepmob",
        licence_ouverte_2(),
        &atm_static("DEEPMOB"),
        vec![
            rt("https://tud.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/vehicle-positions"),
            rt("https://tud.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/trip-updates"),
        ],
    );
    netex_ids(&mut deepmob);
    deepmob.gtfs.post_load = Some(Box::new(|gtfs| {
        for &(id, name, latitude, longitude) in DEEPMOB_STOPS {
            gtfs.add_stop(Stop {
                id: Arc::from(id),
                name: Arc::from(name),
                latitude,
                longitude,
                platform_code: None,
                time_zone: None,
                parent_station_id: None,
                wheelchair_boarding: None,
                code: None,
            });
        }
    }));
    deepmob.map_trip_update = Some(Box::new(|mut trip_update, _| {
        for update in &mut trip_update.stop_time_update {
            if update.stop_id.as_deref() == Some("18548") {
                update.stop_id = Some("18088".to_owned());
            }
        }
        Some(trip_update)
    }));
    deepmob.mode = Mode::NoTu;
    deepmob.get_network_ref = constant("DEEPMOB");

    let mut sngo = cityway(
        "sngo",
        licence_ouverte_2(),
        &atm_static("SNGO"),
        vec![
            rt("https://tnvs.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/trip-updates"),
            rt("https://tnvs.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/vehicle-positions"),
        ],
    );
    sngo.mode = Mode::NoTu;
    sngo.gtfs.always_compute_shape_dist_traveled = true;
    netex_ids(&mut sngo);
    sngo.get_network_ref = constant("SNGO");

    // let mut sngo_giverny = pysae("sngo-giverny", "SNGO-Giverny", None);
    // sngo_giverny.get_network_ref = constant("SNGO");

    let mut astrobus = zenbus("astrobus", "astrobus", None, odbl());
    astrobus.mode = Mode::VpOnly;
    astrobus.get_network_ref = constant("ASTROBUS");
    astrobus.get_destination = Some(last_served_stop_name());

    let mut rezobus = pysae("rezobus", "caux-seine-agglo", odbl());
    rezobus.exclude_scheduled = ExcludeScheduled::Never;
    rezobus.get_network_ref = constant("REZOBUS");
    rezobus.get_destination = Some(last_served_stop_name_or_headsign());

    let mut neva = zenbus("neva", "granville", None, licence_ouverte_2());
    neva.get_network_ref = constant("NEVA");

    let mut ficibus = source(
        "ficibus",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/076-ficibus.zip",
        bus_tracker_gtfs_rt("ficibus"),
    );
    ficibus.mode = Mode::NoTu;
    ficibus.get_network_ref = constant("FICIBUS");
    id_vehicle_ref(&mut ficibus);
    ficibus.get_destination = Some(label_or_headsign());
    netex_refs(&mut ficibus);

    let mut flers = source(
        "flers",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/7d399812-e018-4e35-b3ae-a5ba44c8ad91",
        vec![
            rt(
                "https://flers-agglo.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/FLERS-5197-3181-6523/bin?network=104",
            ),
            rt(
                "https://flers-agglo.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/FLERS-5197-3181-6523/bin?network=104",
            ),
        ],
    );
    flers.mode = Mode::NoTu;
    flers.get_network_ref = constant("NEMUS");

    let mut moca = pysae("moca", "moca", licence_ouverte_2());
    moca.get_network_ref = constant("MOCA");
    let mut hobus = pysae("hobus", "hobus", None);
    hobus.get_network_ref = constant("HOBUS");

    let mut bybus = source(
        "bybus",
        licence_ouverte_2(),
        "https://api.atm.cityway.fr/dataflow/offre-tc/download?provider=BYBUS&dataFormat=GTFS",
        vec![],
    );
    netex_refs(&mut bybus);
    bybus.get_network_ref = constant("BYBUS");

    let mut ibus = zenbus("ibus", "bernay", None, odbl());
    ibus.get_network_ref = constant("IBUS");
    ibus.get_vehicle_ref = Some(Box::new(|_, _| Some("227033".to_owned())));

    let slambus_key = env_or_undefined("SLAMBUS_API_KEY");
    let mut slambus = source(
        "slambus",
        None,
        "https://gtfs.bus-tracker.fr/050-slam.zip",
        vec![
            rt(&format!(
                "https://saintloagglo.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/{slambus_key}/bin"
            )),
            rt(&format!("https://saintloagglo.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/{slambus_key}/bin")),
        ],
    );
    slambus.mode = Mode::NoTu;
    slambus.get_network_ref = constant("SLAMBUS");
    slambus.get_vehicle_ref = Some(Box::new(|vehicle, _| Some(pad_start(vehicle?.label.as_deref()?, 2, '0'))));

    let mut vikibus = source(
        "vikibus",
        None,
        "https://gtfs.bus-tracker.fr/076-vikibus.zip",
        vec![rt("https://gtfs-rt.infra-hubup.fr/ccyn/realtime")],
    );
    vikibus.exclude_scheduled = ExcludeScheduled::Always;
    vikibus.mode = Mode::NoTu;
    vikibus.map_vehicle_position = Some(Box::new(detach_hubup_service_trips));
    vikibus.get_network_ref = constant("VIKIBUS");
    label_vehicle_ref(&mut vikibus);

    let mut sources = vec![
        nomad,
        lia,
        cap_cotentin,
        cherbourg_rennes,
        semo,
        transurbain,
        deepmob,
        sngo,
        // sngo_giverny,
        astrobus,
        rezobus,
        neva,
        ficibus,
        flers,
        moca,
        hobus,
        bybus,
        ibus,
        slambus,
        vikibus,
    ];

    if let Some(key) = env_key("ALTOBUS_API_KEY") {
        let mut altobus = source(
            "altobus",
            None,
            &format!("https://alto.maxtrip.fr/api/v1/Export/Gtfs/alto?apiKey={key}"),
            vec![rt(&format!("https://alto.maxtrip.fr/api/v1/Export/GtfsRealtime/alto?apiKey={key}"))],
        );
        altobus.gtfs.map_time = Some(Box::new(map_hours));
        altobus.exclude_scheduled = ExcludeScheduled::Always;
        altobus.mode = Mode::NoTu;
        altobus.get_network_ref = constant("ALTOBUS");
        altobus.get_destination = Some(last_served_stop_name());
        id_vehicle_ref(&mut altobus);
        sources.push(altobus);
    }

    if let Some(key) = env_key("BOUBET_API_KEY") {
        let mut bagnoles = source(
            "bagnoles",
            None,
            "https://gtfs.bus-tracker.fr/private/061-bagnoles.zip",
            vec![rt(&format!("https://boubet2.maxtrip.fr/api/v1/Export/GtfsRealtime/boubet?apiKey={key}"))],
        );
        bagnoles.static_auth = private_auth();
        bagnoles.mode = Mode::NoTu;
        bagnoles.get_network_ref = constant("BAGNOLES");
        bagnoles.map_trip_update = Some(Box::new(|trip_update, gtfs| {
            let route_id = trip_update.trip.route_id.as_deref()?;
            gtfs.route_by_id.contains_key(route_id).then_some(trip_update)
        }));
        bagnoles.map_vehicle_position = Some(Box::new(|vehicle, gtfs| {
            let route_id = vehicle.trip.as_ref()?.route_id.as_deref()?;
            gtfs.route_by_id.contains_key(route_id).then_some(vehicle)
        }));
        sources.push(bagnoles);
    }

    let mut argentan = source(
        "argentan-bus",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/bccfa3f2-ef45-4b9e-9586-7e117286bc60",
        vec![],
    );
    argentan.get_network_ref = constant("ARGENTAN-BUS");
    netex_refs(&mut argentan);

    let mut cosibus = source(
        "cosibus",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/ff3d0940-f19a-4981-b4b1-6ddbc9c6018f",
        vec![],
    );
    cosibus.get_network_ref = constant("COSIBUS");
    netex_refs(&mut cosibus);

    let mut amibus = source("amibus", None, "https://gtfs.bus-tracker.fr/014-amibus.zip", vec![]);
    amibus.get_network_ref = constant("AMIBUS-VIRE");
    netex_refs(&mut amibus);

    let mut lebus = source("lebus", None, "https://gtfs.bus-tracker.fr/027-lebus.zip", vec![]);
    lebus.get_network_ref = constant("LEBUS");
    netex_refs(&mut lebus);

    let mut paluel = pysae("paluel-navettes", "keolis-navettes-paluel", None);
    paluel.get_network_ref = constant("PALUEL-NAVETTES");

    let mut bac76 = source("bac76", None, "https://gtfs.bus-tracker.fr/076-bac76.zip", vec![]);
    bac76.gtfs.filter_trips = Some(Box::new(|view| {
        view.trip.block = Some(view.route.id.clone());
        true
    }));
    bac76.get_network_ref = constant("BAC-76");
    bac76.get_destination = Some(last_stop_name());

    sources.extend([argentan, cosibus, amibus, lebus, paluel, bac76]);
    Configuration { id: "normandie", compute_delay_ms: 10_000, sources: sources }
}
