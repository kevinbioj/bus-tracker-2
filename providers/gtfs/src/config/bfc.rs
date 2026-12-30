use super::feeds::tdg_proxy;
use super::shared::{
    after_first, constant, env_key, label_vehicle_ref, last_served_stop_name, last_served_stop_name_or_headsign,
    licence_ouverte_2, odbl, pysae, rt, rt_polled, source, split_nth_or_undefined, vehicle_id_from_label,
};
use super::{Configuration, ExcludeScheduled, Mode};

pub fn configuration() -> Configuration {
    let mut beaune = source(
        "beaune",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/c00d487c-4766-4ca1-b736-e7de110331d9",
        vec![
            rt(&tdg_proxy("beaune-cote-et-bus-gtfs-rt-trip-update")),
            rt(&tdg_proxy("beaune-cote-et-bus-gtfs-rt-vehicle-position")),
        ],
    );
    beaune.mode = Mode::NoTu;
    beaune.exclude_scheduled = ExcludeScheduled::Always;
    beaune.map_vehicle_position = Some(Box::new(vehicle_id_from_label));
    beaune.get_network_ref = constant("BEAUNE");

    let mut belfort = source(
        "belfort",
        odbl(),
        "https://www.data.gouv.fr/api/1/datasets/r/797c424e-7d28-4e65-84f6-6677e47d8a6e",
        vec![],
    );
    belfort.get_network_ref = constant("BELFORT");

    let ginko = if let Some(key) = env_key("GINKO_API_KEY") {
        vec![
            rt(&format!("https://api.ginko.voyage/GTFSRT/tripUpdates.do?apiKey={key}")),
            rt_polled(&format!("https://api.ginko.voyage/GTFSRT/serviceAlerts.do?apiKey={key}"), 300_000),
        ]
    } else {
        Vec::new()
    };
    let mut besancon = source("besancon", licence_ouverte_2(), "https://api.ginko.voyage/gtfs-ginko.zip", ginko);
    besancon.gtfs.always_compute_shape_dist_traveled = true;
    besancon.get_network_ref = constant("BESANCON");
    besancon.map_trip_update = Some(Box::new(|mut trip_update, _| {
        trip_update.vehicle = None;
        Some(trip_update)
    }));

    let mut coeur_loire = pysae("coeur-de-loire", "coeur-de-loire", licence_ouverte_2());
    coeur_loire.get_network_ref = constant("COEUR-LOIRE");

    let mut dijon = source(
        "dijon",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/e0dbd217-15cd-4e28-9459-211a27511a34",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/divia-dijon-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/divia-dijon-gtfs-rt-vehicle-position"),
        ],
    );
    dijon.mode = Mode::NoTu;
    dijon.exclude_scheduled = ExcludeScheduled::Always;
    dijon.get_network_ref = constant("DIVIA");
    dijon.get_destination = Some(last_served_stop_name_or_headsign());

    let mut dole = source(
        "dole",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/a8c743ee-e2d4-408c-ac4b-6434b6eaadf9",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/tgd-dole-gtfs-rt-vehicle-position"),
            rt("https://proxy.transport.data.gouv.fr/resource/tgd-dole-gtfs-rt-trip-update"),
        ],
    );
    dole.mode = Mode::NoTu;
    dole.get_network_ref = constant("GRANDOLE");

    let mut creusot = source(
        "le-creusot",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/128b06bc-f263-4530-8e03-395402f87256",
        vec![],
    );
    creusot.gtfs.always_compute_shape_dist_traveled = true;
    creusot.get_network_ref = constant("LE-CREUSOT");

    let mut macon = source(
        "macon",
        odbl(),
        "https://www.data.gouv.fr/api/1/datasets/r/0a01b036-796f-43a3-9c64-a2f6024427b0",
        vec![
            rt("https://trema.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/TREMA-6248-9014-6845/bin"),
            rt("https://trema.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/TREMA-6248-9014-6845/bin"),
        ],
    );
    macon.allow_trip_guessing = true;
    macon.mode = Mode::NoTu;
    macon.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 0)));
    macon.get_network_ref = constant("MACON");
    macon.get_destination = Some(last_served_stop_name());
    label_vehicle_ref(&mut macon);

    let mut mobigo =
        source("mobigo", licence_ouverte_2(), "https://www.viamobigo.fr/ftp/zipopendata/ut.gtfs.zip", vec![]);
    mobigo.get_network_ref = Box::new(|journey, _, _| {
        journey?.agency_id().strip_prefix("UT").map(|department| format!("MOBIGO-{department}"))
    });
    mobigo.map_line_ref = Some(Box::new(|line_ref| after_first(line_ref, ":")));

    let mut montbeliard = source(
        "montbeliard",
        odbl(),
        "https://www.data.gouv.fr/fr/datasets/r/b45aa8d8-4bd4-4528-99c7-acfc980fdb09",
        vec![],
    );
    montbeliard.get_network_ref = constant("EVOLITY");

    let mut vesoul = source(
        "vesoul",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/0d6e6c56-8926-49b3-87e2-13c6f57c136b",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/moova-vesoul-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/moova-vesoul-gtfs-rt-vehicle-position"),
        ],
    );
    vesoul.exclude_scheduled = ExcludeScheduled::Always;
    vesoul.mode = Mode::NoTu;
    vesoul.get_network_ref = constant("MOOVA");

    Configuration {
        id: "bfc",
        compute_delay_ms: 30_000,
        sources: vec![beaune, belfort, besancon, coeur_loire, dijon, dole, creusot, macon, mobigo, montbeliard, vesoul],
    }
}
