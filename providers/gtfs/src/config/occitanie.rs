use std::collections::HashMap;

use super::feeds::{tdg_proxy, tdg_resource};
use super::shared::{
    after_last, constant, label_vehicle_ref, last_served_stop_name, last_stop_name, licence_ouverte_2, odbl, pysae, rt,
    rt_polled, source, strip_bearing_and_use_label, zenbus,
};
use super::{Configuration, ExcludeScheduled, Mode};
use crate::realtime::rt::TripDescriptor;
use crate::static_gtfs::StaticGtfs;

const AGDE_VEHICLES: &[(&str, &str)] = &[
    ("338850002", "109335"),
    ("316640004", "109334"),
    ("308550002", "109337"),
    ("318570002", "123036"),
    ("308550002", "153065"),
    ("302650002", "177017"),
    ("302660001", "189115"),
    ("338850001", "207014"),
    ("314610001", "207015"),
    ("322530001", "207017"),
    ("298720001", "207018"),
];

const LIO_AGENCIES: &[(&str, &str)] = &[
    ("Herault Transport", "HERAULT-TRANSPORT"),
    (".liO 09", "LIO-09"),
    (".liO 11", "LIO-11"),
    (".liO 12", "LIO-12"),
    (".liO 30", "LIO-30"),
    (".liO 31", "LIO-31"),
    (".liO 32", "LIO-32"),
    (".liO 46", "LIO-46"),
    (".liO 48", "LIO-48"),
    (".liO 65", "LIO-65"),
    (".liO 66", "LIO-66"),
    (".liO 81", "LIO-81"),
    (".liO 82", "LIO-82"),
];

const RTCA_TRACKED_LINES: &[&str] = &["1", "2", "3", "4", "5", "6", "7", "8"];

fn rtca_route_id(route_id: &str, gtfs: &StaticGtfs) -> Option<String> {
    gtfs.routes.iter().find(|route| &*route.name == route_id).map(|route| route.id.to_string())
}

fn rtca_stop_id(stop_id: &str, gtfs: &StaticGtfs) -> Option<String> {
    let code = after_last(stop_id, ":");
    gtfs.stops.iter().find(|stop| stop.code.as_deref() == Some(&*code)).map(|stop| stop.id.to_string())
}

fn map_rtca_trip(trip: &mut TripDescriptor, gtfs: &StaticGtfs) {
    trip.trip_id = trip.trip_id.as_deref().map(|trip_id| after_last(trip_id, "C"));
    trip.route_id = trip.route_id.as_deref().and_then(|route_id| rtca_route_id(route_id, gtfs));
}

pub fn configuration() -> Configuration {
    let mut airbus = pysae("airbus-tlz", "airbus-toulouse", None);
    airbus.get_network_ref = constant("AIRBUS-TLZ");

    let vehicles: HashMap<&'static str, &'static str> = AGDE_VEHICLES.iter().copied().collect();
    let mut agde = zenbus("agde", "agdecapbus68429531", Some(vehicles), licence_ouverte_2());
    agde.mode = Mode::VpOnly;
    agde.get_network_ref = constant("CAPBUS");

    let mut ales = source(
        "ales",
        odbl(),
        "https://www.data.gouv.fr/fr/datasets/r/b9a0f32e-4386-454c-8759-b82653fa861e",
        vec![
            rt("https://alesy.plateforme-2cloud.com/api/gtfsrt/tripupdates/ALESY-6574-4401-7572/bin"),
            rt("https://alesy.plateforme-2cloud.com/api/gtfsrt/vehiclepositions/ALESY-6574-4401-7572/bin"),
        ],
    );
    ales.exclude_scheduled = ExcludeScheduled::Always;
    ales.mode = Mode::NoTu;
    ales.get_network_ref = constant("ALESY");
    label_vehicle_ref(&mut ales);

    let mut arles = source(
        "arles",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/52216d2f-072e-4b7d-af0c-15d8d4e98b09",
        vec![
            rt("https://accm.2cloud.app/api/gtfsrt/2.0/tripupdates/LUMIPLAN-2021-4815-1108/bin"),
            rt("https://accm.2cloud.app/api/gtfsrt/2.0/vehiclepositions/LUMIPLAN-2021-4815-1108/bin"),
        ],
    );
    arles.mode = Mode::NoTu;
    arles.exclude_scheduled = ExcludeScheduled::Always;
    arles.get_network_ref = constant("ENVIA");

    let mut auch = zenbus("auch", "auch-alliance", None, licence_ouverte_2());
    auch.get_network_ref = constant("AUCH");

    let mut bagnols = source(
        "bagnols-sur-ceze",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/030-uggo.zip",
        vec![
            rt("https://cagr.2cloud.app/api/gtfsrt/2.0/vehiclepositions/CAGR-3920-8301-5738/bin"),
            rt("https://cagr.2cloud.app/api/gtfsrt/2.0/tripupdates/CAGR-3920-8301-5738/bin"),
        ],
    );
    bagnols.mode = Mode::NoTu;
    bagnols.get_network_ref = constant("BAGNOLS-SUR-CEZE");
    label_vehicle_ref(&mut bagnols);
    bagnols.get_destination = Some(last_served_stop_name());

    let mut beziers = source(
        "beziers",
        odbl(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/rdbm/exports/gtfs-pour-le-pan.zip",
        vec![
            rt("https://feed-beemob-beziers.ratpdev.com/GTFS-RT_tripUpdate/gtfs-rt.bin"),
            rt("https://feed-beemob-beziers.ratpdev.com/GTFS-RT_vehiclePosition/gtfs-rt.bin"),
        ],
    );
    beziers.mode = Mode::NoTu;
    beziers.get_network_ref = constant("BEEMOB");
    beziers.map_vehicle_position = Some(Box::new(strip_bearing_and_use_label));

    let mut carcassonne = source(
        "carcassonne",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/941123b0-004e-4f48-81e7-8c62fb4f07aa",
        vec![
            rt(&tdg_proxy("rtca-carcassonne-gtfs-rt-trip-update")),
            rt(&tdg_proxy("rtca-carcassonne-gtfs-rt-vehicle-position")),
            rt_polled(&tdg_proxy("rtca-carcassonne-gtfs-rt-service-alert"), 120_000),
        ],
    );
    carcassonne.mode = Mode::NoTu;
    carcassonne.exclude_scheduled =
        ExcludeScheduled::When(Box::new(|route| RTCA_TRACKED_LINES.contains(&&*route.name)));
    carcassonne.max_vehicle_position_age_ms = Some(10 * 60_000);
    carcassonne.get_network_ref = constant("RTCA");
    carcassonne.map_trip_update = Some(Box::new(|mut trip_update, gtfs| {
        map_rtca_trip(&mut trip_update.trip, gtfs);
        for update in &mut trip_update.stop_time_update {
            update.stop_id = update.stop_id.as_deref().and_then(|stop_id| rtca_stop_id(stop_id, gtfs));
        }
        Some(trip_update)
    }));
    carcassonne.map_vehicle_position = Some(Box::new(|mut vehicle, gtfs| {
        map_rtca_trip(vehicle.trip.as_mut()?, gtfs);
        vehicle.stop_id = vehicle.stop_id.as_deref().and_then(|stop_id| rtca_stop_id(stop_id, gtfs));
        Some(vehicle)
    }));
    carcassonne.map_alert = Some(Box::new(|mut alert, gtfs| {
        for entity in &mut alert.informed_entity {
            if let Some(id) = entity.route_id.as_deref().and_then(|route_id| rtca_route_id(route_id, gtfs)) {
                entity.route_id = Some(id);
            }
            if let Some(id) = entity.stop_id.as_deref().and_then(|stop_id| rtca_stop_id(stop_id, gtfs)) {
                entity.stop_id = Some(id);
            }
        }
        Some(alert)
    }));

    let mut castres = zenbus("castres", "castreslignesurbaines", None, odbl());
    castres.exclude_scheduled = ExcludeScheduled::Never;
    castres.get_network_ref = constant("LIBELLUS");

    let mut lio = source(
        "lio-global",
        odbl(),
        "https://app.mecatran.com/utw/ws/gtfsfeed/static/lio?apiKey=2b160d626f783808095373766f18714901325e45&type=gtfs_lio",
        vec![
            rt("https://lio.2cloud.app/api/gtfsrt/2.0/tripupdates/LIO65-6765-2617-7480/bin"),
            rt("https://lio.2cloud.app/api/gtfsrt/2.0/vehiclepositions/LIO65-6765-2617-7480/bin"),
        ],
    );
    lio.gtfs.always_compute_shape_dist_traveled = true;
    lio.get_network_ref = Box::new(|journey, _, _| {
        let journey = journey?;
        let route = journey.route();
        if matches!(&*route.name, "213" | "214") {
            return Some("LIO-12".to_owned());
        }
        if &*route.id == "NAV_GRAU" {
            return Some("LIO-30".to_owned());
        }
        if &*route.id == "NAV2_P2V" {
            return Some("LIO-65".to_owned());
        }
        let agency = journey.agency_name();
        LIO_AGENCIES.iter().find(|(name, _)| *name == agency).map(|(_, network)| (*network).to_owned())
    });
    label_vehicle_ref(&mut lio);

    let mut lunel = source(
        "lunel",
        licence_ouverte_2(),
        &tdg_resource(83852),
        vec![
            rt("https://ole.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/OLE-2187-9024-3517/bin"),
            rt("https://ole.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/OLE-2187-9024-3517/bin"),
        ],
    );
    lunel.mode = Mode::NoTu;
    lunel.get_network_ref = constant("LUNEL");
    label_vehicle_ref(&mut lunel);

    let mut narbonne = source(
        "narbonne",
        licence_ouverte_2(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/narbonne/exports/scolaires-sans-tad.zip",
        vec![
            rt("https://feed-citibus-narbonne.ratpdev.com/GTFS-RT/gtfs-rt.bin"),
            rt_polled("https://notify.ratpdev.com/api/networks/RD%20GRAND%20NARBONNE/alerts/gtfsrt", 120_000),
        ],
    );
    narbonne.mode = Mode::NoTu;
    narbonne.get_network_ref = constant("NARBONNE");

    let mut pays_or = source(
        "pays-or",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/84a0902b-ed56-4a09-8eb7-bb58601ba084",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/transpor-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/transpor-gtfs-rt-vehicle-position"),
        ],
    );
    pays_or.exclude_scheduled = ExcludeScheduled::Always;
    pays_or.mode = Mode::NoTu;
    pays_or.get_network_ref = constant("TRANSPOR");
    pays_or.get_destination = Some(last_stop_name());
    pays_or.get_vehicle_ref = Some(Box::new(|vehicle, _| Some(vehicle?.label.as_deref()?.replace(' ', ""))));

    let mut perpignan = source(
        "perpignan",
        licence_ouverte_2(),
        "https://eur.mecatran.com/utw/ws/gtfsfeed/static/perpignan?apiKey=612f606b5e3b0a3e6e1f441a2c4a050f6a345b55",
        vec![
            rt(
                "https://eur.mecatran.com/utw/ws/gtfsfeed/vehicles/perpignan?apiKey=612f606b5e3b0a3e6e1f441a2c4a050f6a345b55",
            ),
            rt(
                "https://eur.mecatran.com/utw/ws/gtfsfeed/realtime/perpignan?apiKey=612f606b5e3b0a3e6e1f441a2c4a050f6a345b55",
            ),
        ],
    );
    perpignan.exclude_scheduled = ExcludeScheduled::Always;
    perpignan.mode = Mode::NoTu;
    perpignan.get_network_ref = constant("SANKEO");
    label_vehicle_ref(&mut perpignan);

    let mut sete = source(
        "sete",
        licence_ouverte_2(),
        "https://drive.google.com/uc?export=download&id=1PUISUlg0tpVFTdr7NOzJ2w9KthNXpQNn",
        vec![rt("https://sete.ceccli.com/gtfs/TripUpdates.pb"), rt("https://sete.ceccli.com/gtfs/VehiclePositions.pb")],
    );
    sete.exclude_scheduled = ExcludeScheduled::Always;
    sete.mode = Mode::NoTu;
    sete.get_network_ref = constant("SAM");
    sete.map_vehicle_position = Some(Box::new(|vehicle, _| vehicle.trip.is_some().then_some(vehicle)));

    Configuration {
        id: "occitanie",
        compute_delay_ms: 30_000,
        sources: vec![
            airbus,
            agde,
            ales,
            arles,
            auch,
            bagnols,
            beziers,
            carcassonne,
            castres,
            lio,
            lunel,
            narbonne,
            pays_or,
            perpignan,
            sete,
        ],
    }
}
