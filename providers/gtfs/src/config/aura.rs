use super::feeds::{tdg_proxy, tdg_resource};
use super::shared::{
    cityway, constant, constant_operator, detach_hubup_service_trips, id_vehicle_ref, label_or_last_served_stop_name,
    label_vehicle_ref, last_served_stop_name, last_stop_name, licence_ouverte_2, odbl, pysae, rt, rt_polled, source,
    split_nth, split_nth_or_undefined, strip_alert_prefixes, strip_bearing_and_use_label, vehicle_id_from_label,
    zenbus,
};
use super::{Configuration, ExcludeScheduled, Mode, SourceOptions};

const CLERMONT_INTERURBAIN_LINES: &[&str] = &[
    "36", "27", "38", "42", "26", "31", "7", "34", "40", "28", "37", "41", "N-P", "L31", "L28", "L29", "L30", "L32",
    "L33", "L34", "L36", "L37", "L38", "L39", "L40", "L41", "L42", "L43", "L44", "L45", "L46", "L47", "L48", "L49",
    "L50", "L51", "L52",
];
fn cars_region(id: &'static str, provider: &str, network_ref: &'static str) -> SourceOptions {
    let mut source = cityway(
        id,
        odbl(),
        &format!("https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider={provider}&dataFormat=gtfs"),
        vec![
            rt(&format!(
                "https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider={provider}&dataFormat=GTFS-RT&dataProfil=OPENDATA"
            )),
            rt_polled(
                &format!(
                    "https://api.oura3.cityway.fr/dataflow/info-transport/download?provider={provider}&dataFormat=GTFS-RT&dataProfil=OPENDATA"
                ),
                120_000,
            ),
        ],
    );
    source.get_network_ref = constant(network_ref);
    source.get_ahead_time = Some(Box::new(|_| 300.0));
    source.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, ":", 2)));
    source.map_stop_ref = Some(Box::new(|stop_ref| split_nth_or_undefined(stop_ref, ":", 3)));
    source.map_trip_ref = Some(Box::new(|trip_ref| split_nth_or_undefined(trip_ref, ":", 2)));
    source
}

fn route_starts_with_e(route_id: Option<&str>) -> bool {
    route_id.is_some_and(|route_id| route_id.starts_with('E'))
}

pub fn configuration() -> Configuration {
    let mut annecy =
        source("annecy", odbl(), "https://www.data.gouv.fr/fr/datasets/r/8b12f6db-9aa7-43dc-a179-013998a1c4c0", vec![]);
    annecy.get_network_ref = constant("SIBRA");

    let mut aubenas = source(
        "aubenas",
        licence_ouverte_2(),
        "https://app.mecatran.com/utw/ws/gtfsfeed/static/aubenas?apiKey=6527571c533049035b6a0d41252853243b1f2a68",
        vec![rt("https://gtfs-rt.infra-hubup.fr/toutenbus/realtime")],
    );
    aubenas.mode = Mode::NoTu;
    aubenas.map_vehicle_position = Some(Box::new(detach_hubup_service_trips));
    aubenas.get_network_ref = constant("AUBENAS");

    let mut aura_e18 = source(
        "aura-e18",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/974cede8-3a14-4c7b-b94d-b2655c31932e",
        vec![
            rt(&tdg_proxy("montelibus-montelimar-gtfs-rt-trip-update")),
            rt(&tdg_proxy("montelibus-montelimar-gtfs-rt-vehicle-position")),
        ],
    );
    aura_e18.mode = Mode::NoTu;
    aura_e18.exclude_scheduled = ExcludeScheduled::Always;
    aura_e18.get_network_ref = constant("AURA-07");
    aura_e18.map_vehicle_position = Some(Box::new(|vehicle, gtfs| {
        if !route_starts_with_e(vehicle.trip.as_ref().and_then(|trip| trip.route_id.as_deref())) {
            return None;
        }
        strip_bearing_and_use_label(vehicle, gtfs)
    }));

    let mut x73 = pysae("aura-express-x73", "x73", None);
    x73.exclude_scheduled = ExcludeScheduled::Never;
    x73.get_network_ref = constant("AURA-EXPRESS");

    let mut bourg = source(
        "bourg-en-bresse",
        licence_ouverte_2(),
        &tdg_resource(84267),
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/rubis-bourg-en-bresse-gtfs-rt-vehicle-position"),
            rt("https://proxy.transport.data.gouv.fr/resource/rubis-bourg-en-bresse-gtfs-rt-trip-update"),
        ],
    );
    bourg.mode = Mode::NoTu;
    bourg.exclude_scheduled = ExcludeScheduled::Always;
    bourg.get_network_ref = constant("BOURG-EN-BRESSE");
    label_vehicle_ref(&mut bourg);

    let mut chabannes = source(
        "chabannes",
        None,
        "https://gtfs-rt.infra-hubup.fr/gtfs/revision/chabannes_current.zip",
        vec![rt("https://gtfs-rt.infra-hubup.fr/chabannes/realtime")],
    );
    chabannes.mode = Mode::NoTu;
    chabannes.get_network_ref = constant("CHABANNES");
    label_vehicle_ref(&mut chabannes);

    let ain = cars_region("cars-region-ain", "CARS_REGION_AIN", "AURA-01");
    let allier = cars_region("cars-region-allier", "ALLIER", "AURA-03");
    let mut ardeche = cars_region("cars-region-ardeche", "ARDECHE", "AURA-07");
    ardeche.gtfs.filter_trips = Some(Box::new(|view| &*view.route.name != "E18"));
    let cantal = cars_region("cars-region-cantal", "CAR_REGION_CANTAL", "AURA-15");
    let drome = cars_region("cars-region-drome", "DROME", "AURA-26");
    let mut express = cars_region("cars-region-express", "CARS_REGION_EXPRESS", "AURA-EXPRESS");
    // La X73 vient de Pysae (`aura-express-x73`), qui fournit aussi les positions et numéros de parc.
    express.gtfs.filter_trips = Some(Box::new(|view| &*view.route.name != "X73"));
    let haute_loire = cars_region("cars-region-haute-loire", "HAUTE_LOIRE", "AURA-43");
    let haute_savoie = cars_region("cars-region-haute-savoie", "HAUTE_SAVOIE", "AURA-74");
    let isere = cars_region("cars-region-isere", "ISERE", "AURA-38");
    let mut loire = cars_region("cars-region-loire", "CARS_REGION_LOIRE", "AURA-42");
    loire.gtfs.filter_trips = Some(Box::new(|view| !matches!(&*view.route.name, "L19" | "L32")));
    let mut loire_philibert = pysae("cars-region-loire-philibert", "philibert-loire", licence_ouverte_2());
    loire_philibert.exclude_scheduled = ExcludeScheduled::Never;
    loire_philibert.get_network_ref = constant("AURA-42");
    loire_philibert.get_destination = Some(last_served_stop_name());
    let puy_dome = cars_region("cars-region-puy-dome", "PUY_DE_DOME", "AURA-63");
    let savoie = cars_region("cars-region-savoie", "SAVOIE", "AURA-73");
    let transaltitude = cars_region("cars-region-transaltitude", "TRANSALTITUDE", "TRANSALTITUDE");

    const CHAMBERY_KEY: &str = "223f2f102c1242570d3f0231326a271940774f72";
    let mut chambery = source(
        "chambery",
        odbl(),
        &format!("https://mwe.mecatran.com/utw/ws/gtfsfeed/static/chambery?apiKey={CHAMBERY_KEY}&type=gtfs_urbain"),
        vec![
            rt(&format!("https://mwe.mecatran.com/utw/ws/gtfsfeed/realtime/chambery?apiKey={CHAMBERY_KEY}")),
            rt(&format!("https://mwe.mecatran.com/utw/ws/gtfsfeed/vehicles/chambery?apiKey={CHAMBERY_KEY}")),
            rt_polled(
                &format!("https://mwe.mecatran.com/utw/ws/gtfsfeed/alerts/chambery?apiKey={CHAMBERY_KEY}"),
                120_000,
            ),
        ],
    );
    chambery.get_network_ref = constant("SYNCHRO");

    let mut chamonix = pysae("chamonix", "chamonix-bus", licence_ouverte_2());
    chamonix.get_network_ref = constant("CHAMONIX");
    chamonix.get_destination = Some(last_served_stop_name());

    let mut clermont = source(
        "clermont-f",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/063-t2c.zip",
        vec![rt(&tdg_proxy("t2c-clermont-gtfs-rt-trip-update"))],
    );
    clermont.allow_trip_guessing = true;
    clermont.gtfs.filter_trips = Some(Box::new(|view| !CLERMONT_INTERURBAIN_LINES.contains(&&*view.route.id)));
    clermont.get_network_ref = constant("T2C");
    clermont.map_trip_update = Some(Box::new(|mut trip_update, _| {
        let route_id = trip_update.trip.route_id.clone();
        let vehicle = trip_update.vehicle.as_mut()?;
        if route_id.as_deref().is_some_and(|route_id| CLERMONT_INTERURBAIN_LINES.contains(&route_id)) {
            return None;
        }
        vehicle.id = vehicle.label.clone();
        Some(trip_update)
    }));

    let mut clermont_int = source(
        "clermont-f-int",
        None,
        "https://gtfs.bus-tracker.fr/063-t2c.zip",
        vec![rt("https://gtfs-rt.infra-hubup.fr/t2c/realtime")],
    );
    clermont_int.gtfs.filter_trips = Some(Box::new(|view| CLERMONT_INTERURBAIN_LINES.contains(&&*view.route.id)));
    clermont_int.mode = Mode::NoTu;
    clermont_int.get_network_ref = constant("T2C");

    let mut cluses = source(
        "cluses",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/0602751c-36aa-445d-88e2-aa4c51c13205",
        vec![],
    );
    cluses.get_network_ref = constant("ARVI");

    let mut evian = source(
        "evian",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/429c8587-676a-4ed3-8279-e67403bc36f4",
        vec![
            rt("https://evad.nuamouv.com/tempsreel/api/gtfs-rt/trip_update"),
            rt("https://evad.nuamouv.com/tempsreel/api/gtfs-rt/vehicle_position"),
        ],
    );
    evian.mode = Mode::NoTu;
    evian.exclude_scheduled = ExcludeScheduled::Always;
    evian.get_network_ref = constant("EVIAN");
    evian.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 0)));

    let mut grenoble_sma = source(
        "grenoble-sma",
        None,
        "https://gtfs.bus-tracker.fr/038-mreso.zip",
        vec![rt_polled("https://data.mobilites-m.fr/api/gtfs/realtime/alert/SMA", 500_000)],
    );
    grenoble_sma.gtfs.filter_trips = Some(Box::new(|view| &**view.agency_id != "TPV"));
    grenoble_sma.get_network_ref = constant("TAG");
    grenoble_sma.get_operator_ref = Some(Box::new(|journey, _| journey.map(|journey| journey.agency_id().to_owned())));

    let mut grenoble_tpv = source(
        "grenoble-tpv",
        None,
        "https://gtfs.bus-tracker.fr/038-mreso.zip",
        vec![rt("https://gtfs-rt.infra-hubup.fr/voiron/realtime")],
    );
    grenoble_tpv.mode = Mode::NoTu;
    grenoble_tpv.gtfs.filter_trips = Some(Box::new(|view| &**view.agency_id == "TPV"));
    grenoble_tpv.map_trip_update = Some(Box::new(|mut trip_update, _| {
        if let Some(trip_id) = trip_update.trip.trip_id.as_mut().filter(|id| !id.is_empty()) {
            *trip_id = format!("TPV{trip_id}");
        }
        if let Some(route_id) = trip_update.trip.route_id.as_mut().filter(|id| !id.is_empty()) {
            *route_id = format!("TPV{route_id}");
        }
        for update in &mut trip_update.stop_time_update {
            if let Some(stop_id) = update.stop_id.as_mut().filter(|id| !id.is_empty()) {
                *stop_id = format!("TPV{stop_id}");
            }
        }
        Some(trip_update)
    }));
    grenoble_tpv.map_vehicle_position = Some(Box::new(|mut vehicle, _| {
        if let Some(trip) = vehicle.trip.as_mut() {
            if let Some(trip_id) = trip.trip_id.as_mut().filter(|id| !id.is_empty()) {
                *trip_id = format!("TPV{trip_id}");
            }
            if let Some(route_id) = trip.route_id.as_mut().filter(|id| !id.is_empty()) {
                *route_id = format!("TPV{route_id}");
            }
        }
        if let Some(stop_id) = vehicle.stop_id.as_mut().filter(|id| !id.is_empty()) {
            *stop_id = format!("TPV{stop_id}");
        }
        Some(vehicle)
    }));
    grenoble_tpv.get_network_ref = constant("TAG");
    grenoble_tpv.get_operator_ref = Some(constant_operator("TPV"));
    grenoble_tpv.get_vehicle_ref = Some(Box::new(|vehicle, _| {
        let vehicle = vehicle?;
        if vehicle.id.as_deref().unwrap_or_default().starts_with("u_") {
            return None;
        }
        vehicle.label.clone()
    }));

    let mut issoire = zenbus("issoire", "agglopaysdissoire", None, None);
    issoire.exclude_scheduled = ExcludeScheduled::Never;
    issoire.get_network_ref = constant("ISSOIRE");

    let mut montbrison = source(
        "montbrison",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/4536fa0a-b880-47ba-9f94-42a6303e584b",
        vec![],
    );
    montbrison.get_network_ref = constant("MONTBRISON");
    montbrison.get_destination = Some(last_stop_name());

    let mut montlucon = source(
        "montlucon",
        odbl(),
        "https://saeiv-p01.navocap.com/NvpGTFS/72/api/static/getzip",
        vec![
            rt(&tdg_proxy("maelis-montlucon-gtfs-rt-trip-update")),
            rt(&tdg_proxy("maelis-montlucon-gtfs-rt-vehicle-position")),
        ],
    );
    montlucon.mode = Mode::NoTu;
    montlucon.get_network_ref = constant("MONTLUCON");

    let mut montelimar = source(
        "montelimar",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/974cede8-3a14-4c7b-b94d-b2655c31932e",
        vec![
            rt(&tdg_proxy("montelibus-montelimar-gtfs-rt-trip-update")),
            rt(&tdg_proxy("montelibus-montelimar-gtfs-rt-vehicle-position")),
        ],
    );
    montelimar.gtfs.filter_trips = Some(Box::new(|view| !view.route.id.starts_with('E')));
    montelimar.mode = Mode::NoTu;
    montelimar.exclude_scheduled = ExcludeScheduled::Always;
    montelimar.get_network_ref = constant("MONTELIMAR");
    montelimar.map_trip_update = Some(Box::new(|trip_update, _| {
        if route_starts_with_e(trip_update.trip.route_id.as_deref()) {
            return None;
        }
        Some(trip_update)
    }));
    montelimar.map_vehicle_position = Some(Box::new(|vehicle, gtfs| {
        if route_starts_with_e(vehicle.trip.as_ref().and_then(|trip| trip.route_id.as_deref())) {
            return None;
        }
        strip_bearing_and_use_label(vehicle, gtfs)
    }));

    let mut morzine = pysae("morzine-avoriaz", "skibus_morzine-avoriaz", None);
    morzine.exclude_scheduled = ExcludeScheduled::Never;
    morzine.get_network_ref = constant("MORZINE-AVORIAZ");
    morzine.get_destination = Some(last_served_stop_name());

    let mut moulins = pysae("moulins", "moulins", licence_ouverte_2());
    moulins.get_network_ref = constant("MOULINS");
    moulins.get_destination = Some(last_served_stop_name());

    let mut porte_isere = pysae("porte-isere", "keolis-9cc4", odbl());
    porte_isere.get_network_ref = constant("RUBAN");
    porte_isere.get_destination = Some(Box::new(|journey, _| {
        let journey = journey?;
        let headsign = journey.headsign()?;
        Some(headsign.replacen(&format!("LIGNE {} - ", journey.route().name), "", 1))
    }));

    let mut puy = source(
        "puy-en-velay",
        licence_ouverte_2(),
        "https://geoportail.lepuyenvelay.fr/data/gtfs/urbain/gtfs_urbain.zip",
        vec![],
    );
    puy.gtfs.always_compute_shape_dist_traveled = true;
    puy.get_network_ref = constant("PUY-EN-VELAY");

    let mut roanne = cityway(
        "roanne",
        odbl(),
        "https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=STAR&dataFormat=GTFS&dataProfil=OPENDATA",
        vec![rt("https://gtfs.bus-tracker.fr/gtfs-rt/roanne/")],
    );
    roanne.mode = Mode::NoTu;
    roanne.map_line_ref = Some(Box::new(|line_ref| {
        let Some(unsirized) = split_nth(line_ref, ":", 2) else {
            return "undefined".to_owned();
        };
        match unsirized.find('x') {
            Some(index) => unsirized[..index].to_owned(),
            None => unsirized,
        }
    }));
    roanne.get_network_ref = constant("ROANNE");
    roanne.get_destination = Some(label_or_last_served_stop_name());
    id_vehicle_ref(&mut roanne);

    let mut rumilly = source(
        "rumilly",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/9ba40024-aa3c-4e5c-b065-47eef0edf4e6",
        vec![
            rt(&tdg_proxy("jybus-rumilly-gtfs-rt-service-alert")),
            rt(&tdg_proxy("jybus-rumilly-gtfs-rt-trip-update")),
            rt(&tdg_proxy("jybus-rumilly-gtfs-rt-vehicle-position")),
        ],
    );
    rumilly.mode = Mode::NoTu;
    rumilly.get_network_ref = constant("RUMILLY");

    let mut st_die = pysae("st-die-des-vosges", "saint-die-des-vosges", None);
    st_die.get_network_ref = constant("ST-DIE-DES-VOSGES");

    let mut st_etienne = cityway(
        "st-etienne",
        licence_ouverte_2(),
        "https://api.stas3.cityway.fr/dataflow/offre-tc/download?provider=STAS&dataFormat=GTFS",
        vec![
            rt("https://api.stas3.cityway.fr/dataflow/horaire-tc-tr/download?provider=STAS&dataFormat=GTFS-RT"),
            rt("https://api.stas3.cityway.fr/dataflow/vehicule-tc-tr/download?provider=STAS&dataFormat=GTFS-RT"),
            rt_polled(
                "https://api.stas3.cityway.fr/dataflow/info-transport/download?provider=STAS&dataFormat=GTFS-RT&dataProfil=OPENDATA",
                120_000,
            ),
        ],
    );
    st_etienne.mode = Mode::NoTu;
    st_etienne.get_network_ref = constant("STAS");
    st_etienne.get_destination = Some(last_served_stop_name());
    st_etienne.map_alert = Some(strip_alert_prefixes("STAS:Line:", "STAS:StopPoint:"));

    let mut valence = source(
        "valence",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/46bf6b5c-68c1-4198-a982-caeee88540a3",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/citea-valence-gtfs-rt-vehicle-position"),
            rt("https://proxy.transport.data.gouv.fr/resource/citea-valence-gtfs-rt-trip-update"),
        ],
    );
    valence.gtfs.always_compute_shape_dist_traveled = true;
    valence.exclude_scheduled = ExcludeScheduled::Always;
    valence.get_network_ref = constant("CITEA");

    let mut valloire = pysae("valloire", "valloire", None);
    valloire.get_network_ref = constant("VALLOIRE");

    let mut vichy = source(
        "vichy",
        licence_ouverte_2(),
        "https://h36.hanoverdisplays.com/keolis_vichy/gtfs/prod/GTFS_Prod_keolis_vichy.zip",
        vec![
            rt(&tdg_proxy("mobivie-vichy-gtfs-rt-trip-update")),
            rt(&tdg_proxy("mobivie-vichy-gtfs-rt-vehicle-position")),
        ],
    );
    vichy.mode = Mode::NoTu;
    vichy.exclude_scheduled = ExcludeScheduled::Always;
    vichy.map_vehicle_position = Some(Box::new(vehicle_id_from_label));
    vichy.get_network_ref = constant("MOBIVIE");

    let mut vienne = source(
        "vienne",
        odbl(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/vienne-mobi/exports/medias.zip",
        vec![
            rt("https://feed-vienne-mobi.ratpdev.com/GTFS-RT/gtfs-rt.bin"),
            rt_polled("https://notify.ratpdev.com/api/networks/VIENNE%20MOBI/alerts/gtfsrt", 120_000),
        ],
    );
    vienne.mode = Mode::NoTu;
    vienne.get_network_ref = constant("VIENNE");
    label_vehicle_ref(&mut vienne);

    Configuration {
        id: "aura",
        compute_delay_ms: 30_000,
        sources: vec![
            annecy,
            aubenas,
            aura_e18,
            x73,
            bourg,
            chabannes,
            ain,
            allier,
            ardeche,
            cantal,
            drome,
            express,
            haute_loire,
            haute_savoie,
            isere,
            loire,
            loire_philibert,
            puy_dome,
            savoie,
            transaltitude,
            chambery,
            chamonix,
            clermont,
            clermont_int,
            cluses,
            evian,
            grenoble_sma,
            grenoble_tpv,
            issoire,
            montbrison,
            montlucon,
            montelimar,
            morzine,
            moulins,
            porte_isere,
            puy,
            roanne,
            rumilly,
            st_die,
            st_etienne,
            valence,
            valloire,
            vichy,
            vienne,
        ],
    }
}
