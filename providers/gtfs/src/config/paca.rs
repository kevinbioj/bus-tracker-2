use super::shared::{
    configuration, constant, detach_hubup_service_trips, headsign, label_vehicle_ref, last_served_stop_name,
    licence_ouverte_2, named, netex_line_ref, odbl, pad_start, pysae, rt, rt_polled, source, vehicle_id_from_label,
    zenbus,
};
use super::{Configuration, ExcludeScheduled, Mode, StopArrivals};

pub fn load() -> Configuration {
    let mut avignon = source(
        "avignon",
        licence_ouverte_2(),
        "https://api.maas-fr.cityway.fr/dataflow/offre-tc/download?provider=ORIZO&dataFormat=GTFS",
        vec![
            rt("https://api.maas-fr.cityway.fr/dataflow/vehicule-tc-tr/download?provider=ORIZO&dataFormat=GTFS-RT"),
            rt("https://api.maas-fr.cityway.fr/dataflow/horaire-tc-tr/download?provider=ORIZO&dataFormat=GTFS-RT"),
        ],
    );
    avignon.mode = Mode::NoTu;
    avignon.get_network_ref = constant("ORIZO");

    let mut briancon = source(
        "briancon",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/3ee23301-f454-4175-ba53-4734c30d5245",
        vec![],
    );
    briancon.gtfs.always_compute_shape_dist_traveled = true;
    briancon.get_network_ref = constant("BRIANCON");

    let mut cannes = source(
        "cannes",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/47bc8088-6c72-43ad-a959-a5bbdd1aa14f",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/palmbus-cannes-gtfs-rt-vehicle-position"),
            rt("https://proxy.transport.data.gouv.fr/resource/palmbus-cannes-gtfs-rt-trip-update"),
        ],
    );
    cannes.exclude_scheduled = ExcludeScheduled::Always;
    cannes.mode = Mode::NoTu;
    cannes.get_network_ref = constant("PALMBUS");

    let mut cavaillon = named(pysae("cavaillon", "cavaillon"), licence_ouverte_2());
    cavaillon.get_network_ref = constant("CAVAILLON");
    cavaillon.map_line_ref = Some(Box::new(netex_line_ref));

    let mut coeur_var = named(pysae("coeur-var", "lr-coeurduvar"), licence_ouverte_2());
    coeur_var.exclude_scheduled = ExcludeScheduled::Never;
    coeur_var.gtfs.always_compute_shape_dist_traveled = true;
    coeur_var.get_network_ref = constant("COEUR-VAR");

    let mut digne = source(
        "digne-les-bains",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/0d9ebca0-d18e-44ad-ab95-d89e8a72d781",
        vec![],
    );
    digne.gtfs.always_compute_shape_dist_traveled = true;
    digne.get_network_ref = constant("DIGNE-LES-BAINS");
    digne.get_destination = Some(last_served_stop_name());

    let mut draguignan = named(pysae("draguignan", "draguignan"), licence_ouverte_2());
    draguignan.get_network_ref = constant("DRAGUIGNAN");

    let mut durance = source(
        "durance-luberon-verdon",
        licence_ouverte_2(),
        "https://www.datasud.fr/fr/dataset/datasets/3941/resource/5123/download/",
        vec![],
    );
    durance.gtfs.always_compute_shape_dist_traveled = true;
    durance.gtfs.filter_trips = Some(Box::new(|view| !view.route.name.starts_with("PMR")));
    durance.get_network_ref = constant("DURANCE-LUBERON-VERDON");

    let mut esterel = named(pysae("esterel", "agglobus-cavem"), licence_ouverte_2());
    esterel.exclude_scheduled = ExcludeScheduled::Never;
    esterel.gtfs.always_compute_shape_dist_traveled = true;
    esterel.get_network_ref = constant("ESTEREL");

    let mut gap = source(
        "gap",
        licence_ouverte_2(),
        "https://gtfs-rt.infra-hubup.fr/cagtd/current/gtfs",
        vec![rt("https://gtfs-rt.infra-hubup.fr/cagtd/realtime")],
    );
    gap.gtfs.always_compute_shape_dist_traveled = true;
    gap.mode = Mode::NoTu;
    gap.map_vehicle_position = Some(Box::new(detach_hubup_service_trips));
    gap.get_network_ref = constant("GAP");
    label_vehicle_ref(&mut gap);

    let mut mende = named(zenbus("mende", "MAX", None), odbl());
    mende.exclude_scheduled = ExcludeScheduled::Never;
    mende.get_network_ref = constant("MENDE");

    let mut menton = source(
        "menton",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/72609821-2459-47fb-a63b-3dbbc0d96c92",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/zest-menton-riviera-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/zest-menton-riviera-gtfs-rt-vehicle-position"),
        ],
    );
    menton.exclude_scheduled = ExcludeScheduled::Always;
    menton.mode = Mode::NoTu;
    menton.map_vehicle_position = Some(Box::new(|vehicle, _| Some(vehicle_id_from_label(vehicle))));
    menton.get_network_ref = constant("ZESTBUS");

    let mut nice = source(
        "nice",
        licence_ouverte_2(),
        "https://chouette.enroute.mobi/api/v1/datas/OpendataRLA/gtfs.zip",
        vec![
            rt("https://ara-api.enroute.mobi/rla/gtfs/trip-updates"),
            rt("https://ara-api.enroute.mobi/rla/gtfs/vehicle-positions"),
        ],
    );
    nice.mode = Mode::NoTu;
    nice.get_network_ref = constant("LIGNES-AZUR");

    let mut nimes = source(
        "nimes",
        licence_ouverte_2(),
        "https://transport-data-gouv-fr-resource-history-prod.cellar-c2.services.clever-cloud.com/82911/82911.20260915.041545.105896.zip",
        vec![
            rt("https://gtfs.bus-tracker.fr/gtfs-rt/tango/trip-updates"),
            rt("https://gtfs.bus-tracker.fr/gtfs-rt/tango/vehicle-positions"),
        ],
    );
    nimes.exclude_scheduled = ExcludeScheduled::Always;
    nimes.mode = Mode::NoTu;
    nimes.get_network_ref = constant("TANGO");

    let mut ecrins = named(pysae("pays-ecrins", "pays-des-ecrins"), licence_ouverte_2());
    ecrins.get_network_ref = constant("PAYS-ECRINS");

    let mut serre_poncon = source(
        "serre-poncon",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/00729dab-d14a-4412-90f3-1985738bd1e4",
        vec![],
    );
    serre_poncon.gtfs.always_compute_shape_dist_traveled = true;
    serre_poncon.get_network_ref = constant("SERRE-PONCON");

    let mut toulon = source(
        "toulon",
        licence_ouverte_2(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/rd-toulon/exports/gtfs-complet.zip",
        vec![
            rt("https://feed-rdtpm-toulon.ratpdev.com/VehiclePosition/GTFS-RT"),
            rt("https://feed-rdtpm-toulon.ratpdev.com/TripUpdate/GTFS-RT"),
            rt_polled("https://notify.ratpdev.com/api/networks/RD%20TPM/alerts/gtfsrt", 120_000),
        ],
    );
    toulon.mode = Mode::NoTu;
    toulon.exclude_scheduled = ExcludeScheduled::Always;
    toulon.get_network_ref = constant("MISTRAL");
    toulon.get_vehicle_ref = Some(Box::new(|vehicle, _| Some(pad_start(vehicle?.label.as_deref()?, 3, '0'))));
    toulon.get_destination = Some(headsign());

    let mut telepherique = source(
        "toulon-telepherique",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/9bba0b17-2863-4ee1-a38a-c7a445f820d1",
        vec![],
    );
    telepherique.get_network_ref = constant("MISTRAL");

    let mut trsi = source(
        "transdev-trsi",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/transdev-trsi.zip",
        vec![rt("https://www.data.gouv.fr/api/1/datasets/r/74db080b-3d7c-4f30-8811-b344e79f4092")],
    );
    trsi.has_real_vehicles = Some(false);
    trsi.stop_arrivals = StopArrivals::All;
    trsi.get_network_ref = constant("SNCF-15");
    trsi.get_vehicle_ref =
        Some(Box::new(|_, journey| Some(journey?.trip_id().split('@').next().unwrap_or("").to_owned())));
    trsi.get_destination = Some(last_served_stop_name());
    trsi.map_line_ref = Some(Box::new(|line_ref| format!("TRSI_{line_ref}")));
    trsi.map_trip_update = Some(Box::new(|mut trip_update, _| {
        trip_update.vehicle = None;
        Some(trip_update)
    }));

    let mut zou_proximite = source(
        "zou-proximite",
        licence_ouverte_2(),
        "https://www.datasud.fr/fr/dataset/datasets/3745/resource/5016/download/",
        vec![
            rt("https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_trips_ZOU_proximite.pb"),
            rt_polled("https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_SA_ZOU_proximite.pb", 120_000),
        ],
    );
    zou_proximite.gtfs.always_compute_shape_dist_traveled = true;
    zou_proximite.get_network_ref = constant("ZOU");
    zou_proximite.map_line_ref = Some(Box::new(|line_ref| line_ref.replacen("ZOP:", "", 1)));

    let mut zou_express = source(
        "zou-express",
        licence_ouverte_2(),
        "https://www.datasud.fr/fr/dataset/datasets/3743/resource/5153/download/",
        vec![
            rt("https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_trips_ZOU_express.pb"),
            rt_polled("https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_SA_ZOU_express.pb", 120_000),
        ],
    );
    zou_express.gtfs.always_compute_shape_dist_traveled = true;
    zou_express.gtfs.filter_trips = Some(Box::new(|view| &**view.agency_id == "EXP"));
    zou_express.get_network_ref = constant("ZOU");
    zou_express.map_line_ref = Some(Box::new(|line_ref| line_ref.replacen("ZOE:", "", 1)));

    configuration(
        "paca",
        30_000,
        vec![
            avignon,
            briancon,
            cannes,
            cavaillon,
            coeur_var,
            digne,
            draguignan,
            durance,
            esterel,
            gap,
            mende,
            menton,
            nice,
            nimes,
            ecrins,
            serre_poncon,
            toulon,
            telepherique,
            trsi,
            zou_proximite,
            zou_express,
        ],
    )
}
