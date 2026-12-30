use std::sync::Arc;

use regex::Regex;

use super::feeds::tdg_resource;
use super::shared::{
    constant, label_vehicle_ref, last_served_stop_name, last_served_stop_name_or_headsign, licence_ouverte_2, pysae,
    rt, source, split_nth_or_undefined,
};
use super::{Configuration, ExcludeScheduled, Mode, SourceOptions};
use crate::static_gtfs::StaticGtfs;

fn guadeloupe_time_zone(gtfs: &mut StaticGtfs) {
    let zone: Arc<str> = Arc::from("America/Guadeloupe");
    let agencies: Vec<u32> = gtfs.routes.iter().map(|route| route.agency).collect();
    for agency in agencies {
        gtfs.agencies[agency as usize].time_zone = zone.clone();
    }
}

fn clean_kariles_names(gtfs: &mut StaticGtfs) {
    guadeloupe_time_zone(gtfs);
    let suffix = Regex::new(r"-[0-9]+$").unwrap();
    let clean = |name: &str| -> Arc<str> { Arc::from(suffix.replace(name, "").trim()) };
    for stop in &mut gtfs.stops {
        stop.name = clean(&stop.name);
    }
    for area in gtfs.stop_areas.values_mut() {
        area.name = clean(&area.name);
    }
    for trip in &mut gtfs.trips {
        trip.headsign = trip.headsign.as_deref().map(clean);
    }
    for route in &mut gtfs.routes {
        if let Some((number, _)) = route.name.split_once(' ') {
            route.name = Arc::from(number);
        }
    }
}

fn kariles(id: &'static str, resource: u32) -> SourceOptions {
    let mut source = source(id, licence_ouverte_2(), &tdg_resource(resource), vec![]);
    source.gtfs.post_load = Some(Box::new(clean_kariles_names));
    source.get_network_ref = constant("KARILES");
    source.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, " ", 0)));
    source
}

pub fn configuration() -> Configuration {
    let kariles_nord = kariles("971-kariles-nord-grande-terre", 84362);
    let kariles_ouest = kariles("971-kariles-cote-sous-le-vent", 84363);

    let mut karulis = source(
        "971-karulis",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/ac89688b-252b-4b23-9e97-39226402cf2b",
        vec![],
    );
    karulis.gtfs.always_compute_shape_dist_traveled = true;
    karulis.gtfs.post_load = Some(Box::new(guadeloupe_time_zone));
    karulis.get_network_ref = constant("KARULIS");

    let mut tungt = source(
        "971-tungt",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/dbfbff0f-46b6-44d5-a4d4-60d4ac645026",
        vec![],
    );
    tungt.gtfs.always_compute_shape_dist_traveled = true;
    tungt.gtfs.post_load = Some(Box::new(guadeloupe_time_zone));
    tungt.get_network_ref = constant("TUNGT");
    tungt.get_destination = Some(Box::new(|journey, _| {
        let journey = journey?;
        journey.last_stop_name().or_else(|| journey.headsign().map(str::to_owned))
    }));

    let mut sud_lib = source(
        "972-sud-lib",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/972-sudlib.zip",
        vec![rt("https://pysae.com/api/v2/groups/sud_lib/gtfs-rt")],
    );
    sud_lib.mode = Mode::NoTu;
    sud_lib.get_network_ref = constant("SUD-LIB");
    label_vehicle_ref(&mut sud_lib);

    let mut alterneo = source(
        "974-alterneo",
        licence_ouverte_2(),
        "https://transport.data.gouv.fr/resources/80676/download",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/alterneo-civis-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/alterneo-civis-gtfs-rt-vehicle-position"),
        ],
    );
    alterneo.mode = Mode::NoTu;
    alterneo.exclude_scheduled = ExcludeScheduled::Always;
    alterneo.get_network_ref = constant("ALTERNEO");
    alterneo.get_destination = Some(last_served_stop_name_or_headsign());

    let mut car_jaune = pysae("974-car-jaune", "car-jaune", licence_ouverte_2());
    car_jaune.get_network_ref = constant("CAR-JAUNE");

    let mut citalis = source("974-citalis", None, "https://gtfs.bus-tracker.fr/974-citalis.zip", vec![]);
    citalis.get_network_ref = constant("CITALIS");

    let mut karouest = pysae("974-karouest", "semto-2", None);
    karouest.exclude_scheduled = ExcludeScheduled::Never;
    karouest.get_network_ref = constant("KAROUEST");
    karouest.get_destination = Some(last_served_stop_name());

    Configuration {
        id: "outremer",
        compute_delay_ms: 30_000,
        sources: vec![kariles_nord, kariles_ouest, karulis, tungt, sud_lib, alterneo, car_jaune, citalis, karouest],
    }
}
