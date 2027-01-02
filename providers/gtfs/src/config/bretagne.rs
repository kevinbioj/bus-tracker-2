use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use super::feeds::bus_tracker_gtfs_rt;
use super::feeds::tdg_proxy;
use super::shared::{
    constant, id_vehicle_ref, label_or_headsign, label_vehicle_ref, last_served_stop_name, licence_ouverte_2, odbl,
    pysae, rt, rt_polled, source, split_nth_or_undefined, strip_bearing_and_use_label,
};
use super::{Configuration, ExcludeScheduled, Mode};
use crate::equipments::EquipmentFeed;
use crate::static_gtfs::RouteType;
use crate::util::js::{js_number, number_to_string};

const ANONYMIZATION_OFFSET: f64 = 268_435_456.0;

fn bibus_number(id: Option<&str>) -> String {
    let number = match id {
        Some(id) => js_number(id) - ANONYMIZATION_OFFSET,
        None => f64::NAN,
    };
    number_to_string(number)
}

pub fn configuration() -> Configuration {
    let mut bzh22 = source(
        "breizhgo-22",
        licence_ouverte_2(),
        "https://www.korrigo.bzh/ftp/OPENDATA/BREIZHGO_CAR_22.gtfs.zip",
        vec![rt("https://www.korrigo.bzh/ftp/OPENDATA/gtfsrt/TIBUS.GtfsRt.pb")],
    );
    bzh22.get_network_ref = constant("BREIZHGO");

    let mut bzh29 =
        source("breizhgo-29", odbl(), "https://www.korrigo.bzh/ftp/OPENDATA/BREIZHGO_CAR_29.gtfs.zip", vec![]);
    bzh29.mode = Mode::NoTu;
    bzh29.get_network_ref = constant("BZH29");

    let mut bzh35 = source(
        "breizhgo-35",
        licence_ouverte_2(),
        "https://www.korrigo.bzh/ftp/OPENDATA/BREIZHGO_CAR_35.gtfs.zip",
        vec![rt("https://www.korrigo.bzh/ftp/OPENDATA/gtfsrt/BREIZHGO_CAR_35.GtfsRt.pb")],
    );
    bzh35.get_network_ref = constant("BREIZHGO");

    let mut bzh56 = source(
        "breizhgo-56",
        licence_ouverte_2(),
        "https://www.korrigo.bzh/ftp/OPENDATA/BREIZHGO_CAR_56.gtfs.zip",
        vec![],
    );
    bzh56.get_network_ref = constant("BREIZHGO");

    let mut bzh_rp = pysae("breizhgo-rp", "breizhgo-lrr", odbl());
    bzh_rp.mode = Mode::All;
    bzh_rp.exclude_scheduled = ExcludeScheduled::Never;
    bzh_rp.get_network_ref = constant("BREIZHGO");

    let last_positions: Arc<Mutex<HashMap<String, (f32, f32)>>> = Arc::new(Mutex::new(HashMap::new()));
    let mut brest = source(
        "brest",
        licence_ouverte_2(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/bibus/exports/medias.zip",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/bibus-brest-gtfs-rt-vehicle-position"),
            rt("https://proxy.transport.data.gouv.fr/resource/bibus-brest-gtfs-rt-trip-update"),
            rt_polled("https://proxy.transport.data.gouv.fr/resource/bibus-brest-gtfs-rt-alerts", 120_000),
        ],
    );
    brest.mode = Mode::NoTu;
    brest.get_network_ref = constant("BIBUS");
    brest.map_trip_update = Some(Box::new(|mut trip_update, _| {
        if let Some(vehicle) = trip_update.vehicle.as_mut()
            && let Some(id) = vehicle.id.as_deref()
        {
            vehicle.id = Some(bibus_number(Some(id)));
        }
        for update in &mut trip_update.stop_time_update {
            if let Some(sequence) = update.stop_sequence.as_mut() {
                *sequence += 1;
            }
        }
        Some(trip_update)
    }));
    let positions = last_positions.clone();
    brest.map_vehicle_position = Some(Box::new(move |mut vehicle, _| {
        let number = bibus_number(vehicle.vehicle.as_ref().and_then(|vehicle| vehicle.id.as_deref()));
        if let Some(descriptor) = vehicle.vehicle.as_mut() {
            descriptor.id = Some(number.clone());
        }
        let position = vehicle.position.as_ref()?;
        let mut positions = positions.lock().unwrap();
        if positions.get(&number) == Some(&(position.latitude, position.longitude)) {
            return None;
        }
        positions.insert(number, (position.latitude, position.longitude));
        Some(vehicle)
    }));

    let mut fougeres = source(
        "fougeres",
        odbl(),
        "https://www.data.gouv.fr/fr/datasets/r/665d6c43-598d-4d9d-aa98-206072f4dfa0",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/surf-fougeres-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/surf-fougeres-gtfs-rt-vehicle-position"),
        ],
    );
    fougeres.exclude_scheduled = ExcludeScheduled::Always;
    fougeres.mode = Mode::NoTu;
    fougeres.get_network_ref = constant("SURF");

    let mut guingamp = source(
        "guingamp-paimpol",
        odbl(),
        "https://www.data.gouv.fr/api/1/datasets/r/52057eec-3786-444c-8696-8473c4c6888e",
        vec![
            rt(&tdg_proxy("axeo-guingamp-gtfs-rt-vehicle-position")),
            rt(&tdg_proxy("axeo-guingamp-gtfs-rt-trip-update")),
        ],
    );
    guingamp.mode = Mode::NoTu;
    guingamp.get_network_ref = constant("GUINGAMP-PAIMPOL");
    label_vehicle_ref(&mut guingamp);

    let mut landerneau = pysae("landerneau", "ar-bus", None);
    landerneau.exclude_scheduled = ExcludeScheduled::Never;
    landerneau.get_network_ref = constant("LANDERNEAU");

    let mut lorient = source(
        "lorient",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/056-izilo.zip",
        vec![
            rt("https://feed-rdla-lorient.ratpdev.com/GTFS-RT"),
            rt_polled("https://proxy.transport.data.gouv.fr/resource/ctrl-lorient-gtfs-rt-alerts", 120_000),
        ],
    );
    lorient.get_network_ref = constant("IZILO");
    lorient.get_destination = Some(last_served_stop_name());
    label_vehicle_ref(&mut lorient);

    let mut morlaix = source(
        "morlaix",
        odbl(),
        "https://www.korrigo.bzh/ftp/OPENDATA/LINEOTIM_Complet.gtfs.zip",
        bus_tracker_gtfs_rt("morlaix"),
    );
    morlaix.mode = Mode::NoTu;
    morlaix.get_network_ref = constant("MORLAIX");
    id_vehicle_ref(&mut morlaix);
    morlaix.get_destination = Some(label_or_headsign());

    let mut pontivy = pysae("pontivy", "pondibus", odbl());
    pontivy.exclude_scheduled = ExcludeScheduled::Never;
    pontivy.gtfs.always_compute_shape_dist_traveled = true;
    pontivy.get_network_ref = constant("PONTIVY");
    pontivy.get_destination = Some(last_served_stop_name());

    let mut quiberon = pysae("quiberon", "glazgo", odbl());
    quiberon.exclude_scheduled = ExcludeScheduled::Never;
    quiberon.gtfs.always_compute_shape_dist_traveled = true;
    quiberon.get_network_ref = constant("QUIBERON");

    let mut quimper = source(
        "quimper",
        odbl(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/qbo/exports/medias.zip",
        vec![
            rt("https://feed-qub-quimper.ratpdev.com/GTFS-RT_tripUpdate/gtfs-rt.bin"),
            rt("https://feed-qub-quimper.ratpdev.com/GTFS-RT_vehiclePosition/gtfs-rt.bin"),
            rt_polled("https://notify.ratpdev.com/api/networks/RD%20QUIMPER/alerts/gtfsrt", 120_000),
        ],
    );
    quimper.mode = Mode::NoTu;
    quimper.get_network_ref = constant("QUB");
    quimper.map_vehicle_position = Some(Box::new(strip_bearing_and_use_label));

    let mut quimperle = source(
        "quimperle",
        licence_ouverte_2(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/tbk/exports/export-pan.zip",
        vec![rt_polled(
            "https://proxy.transport.data.gouv.fr/resource/tbk-quimperle-communaute-gtfs-rt-alerts",
            120_000,
        )],
    );
    quimperle.get_network_ref = constant("TBK");
    quimperle.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 0)));
    quimperle.map_alert = Some(Box::new(|mut alert, _| {
        for entity in &mut alert.informed_entity {
            if let Some(route_id) = entity.route_id.as_mut()
                && !route_id.contains('-')
            {
                route_id.push_str("-652");
            }
        }
        Some(alert)
    }));

    let mut rennes = source(
        "rennes",
        odbl(),
        "https://eu.ftp.opendatasoft.com/star/gtfs/GTFS_STAR_BUS_METRO_EN_COURS.zip",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/star-rennes-integration-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/star-rennes-integration-gtfs-rt-vehicle-position"),
            rt_polled("https://proxy.transport.data.gouv.fr/resource/star-rennes-integration-gtfs-rt-alerts", 120_000),
        ],
    );
    rennes.gtfs.filter_trips = Some(Box::new(|view| view.route.route_type != RouteType::Subway));
    rennes.exclude_scheduled = ExcludeScheduled::Always;
    rennes.mode = Mode::NoTu;
    rennes.get_network_ref = constant("STAR");
    rennes.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 1)));

    let mut rennes_metro = source(
        "rennes-metro",
        odbl(),
        "https://eu.ftp.opendatasoft.com/star/gtfs/GTFS_STAR_BUS_METRO_EN_COURS.zip",
        vec![rt("https://gtfs.bus-tracker.fr/gtfs-rt/star/trip-updates")],
    );
    rennes_metro.gtfs.filter_trips = Some(Box::new(|view| view.route.route_type == RouteType::Subway));
    rennes_metro.gtfs.ignore_blocks = true;
    rennes_metro.exclude_scheduled = ExcludeScheduled::Always;
    rennes_metro.equipments = Some(EquipmentFeed::Star);
    rennes_metro.get_ahead_time = Some(Box::new(|journey| {
        let is_identified = journey.is_some_and(|journey| journey.vehicle_descriptor().is_some());
        if is_identified { 180.0 } else { 0.0 }
    }));
    rennes_metro.get_network_ref = constant("STAR");
    rennes_metro.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 1)));

    let mut saint_brieuc = source(
        "saint-brieuc",
        odbl(),
        "https://www.data.gouv.fr/api/1/datasets/r/9bccfc79-5d35-4fc3-8296-526b791fc950",
        vec![],
    );
    saint_brieuc.get_network_ref = constant("TUB");

    let mut saint_malo = source(
        "saint-malo",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/3bd31fbe-93f4-432d-ade7-ee8d69897880",
        vec![rt(&tdg_proxy("mat-st-malo-gtfs-rt"))],
    );
    saint_malo.mode = Mode::NoTu;
    saint_malo.exclude_scheduled = ExcludeScheduled::Always;
    saint_malo.get_network_ref = constant("MAT");
    label_vehicle_ref(&mut saint_malo);

    let mut oceane = source(
        "transdev-oceane",
        None,
        "https://gtfs-rt.infra-hubup.fr/tdoceane/current/revision/gtfs",
        vec![rt("https://gtfs-rt.infra-hubup.fr/tdoceane/realtime")],
    );
    oceane.gtfs.always_compute_shape_dist_traveled = true;
    oceane.mode = Mode::NoTu;
    oceane.get_network_ref = constant("BZHOCEANE");
    oceane.map_line_ref = Some(Box::new(|line_ref| format!("TDO{line_ref}")));

    let mut vannes = source(
        "vannes",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/565533c0-64ae-44d6-9dfa-169be5b805c6",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/kiceo-vannes-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/kiceo-vannes-gtfs-rt-vehicle-position"),
            rt_polled("https://proxy.transport.data.gouv.fr/resource/kiceo-vannes-gtfs-rt-service-alert", 120_000),
        ],
    );
    vannes.mode = Mode::NoTu;
    vannes.exclude_scheduled = ExcludeScheduled::Always;
    vannes.get_network_ref = constant("KICEO");
    label_vehicle_ref(&mut vannes);
    vannes.is_valid_journey = Some(Box::new(|journey| {
        journey
            .line
            .as_ref()
            .is_some_and(|line| ["CREACEO", "MATINEO", "MOBICEO"].iter().any(|suffix| line.reference.ends_with(suffix)))
            || journey.destination.is_some()
            || journey.calls.as_ref().is_some_and(|calls| calls.iter().any(|call| call.call_status == "UNSCHEDULED"))
    }));

    let mut vitre =
        source("vitre", licence_ouverte_2(), "https://gtfs.bus-tracker.fr/035-mova.zip", bus_tracker_gtfs_rt("vitre"));
    vitre.mode = Mode::NoTu;
    vitre.get_network_ref = constant("VITRE");
    id_vehicle_ref(&mut vitre);
    vitre.get_destination = Some(label_or_headsign());

    Configuration {
        id: "bretagne",
        compute_delay_ms: 30_000,
        sources: vec![
            bzh22,
            bzh29,
            bzh35,
            bzh56,
            bzh_rp,
            brest,
            fougeres,
            guingamp,
            landerneau,
            lorient,
            morlaix,
            pontivy,
            quiberon,
            quimper,
            quimperle,
            rennes,
            rennes_metro,
            saint_brieuc,
            saint_malo,
            oceane,
            vannes,
            vitre,
        ],
    }
}
