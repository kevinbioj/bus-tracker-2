use regex::Regex;

use super::feeds::{tdg_proxy, tdg_resource};
use super::shared::{
    constant, detach_hubup_service_trips, label_vehicle_ref, last_served_stop_name, licence_ouverte_2, odbl, pysae, rt,
    rt_polled, source, zenbus,
};
use super::{Configuration, ExcludeScheduled, Mode};
use crate::util::js::{js_number, number_to_string};

const ANGERS_ROUTES: &[&str] = &[
    "01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "20", "21", "22", "23", "24", "25", "A",
    "B", "C", "NavM", "Tbus",
];

fn aleop_vehicle_ref(label: Option<&str>, license_plate: Option<&str>, digit: &Regex) -> Option<String> {
    let label = label?;
    if label.contains('→') || label.contains('>') {
        return None;
    }
    if !digit.is_match(label) {
        return None;
    }
    let number = js_number(label);
    if (217.0..=226.0).contains(&number) && number != 224.0 {
        return Some(license_plate.unwrap_or(label).to_owned());
    }
    let plate_number = license_plate.map(js_number);
    let base = match (license_plate, plate_number) {
        (None, _) => label,
        (Some(_), Some(plate)) if (1.0..=5.0).contains(&plate) => label,
        (Some(plate), _) => plate,
    };
    let normalized: String = base.chars().filter(|c| *c != '-' && *c != ' ').collect();
    if ["DJ328QV", "DJ359QV", "DJ384QV", "DJ394QV", "EF694KE"].contains(&normalized.as_str()) {
        return Some(normalized);
    }
    Some(label.to_owned())
}

pub fn configuration() -> Configuration {
    let mut airbus_nantes = pysae("airbus-nantes", "airbus-nantes", None);
    airbus_nantes.get_network_ref = constant("AIRBUS-NTE");
    let mut airbus_snr = pysae("airbus-st-nazaire", "airbus-st-nazaire", None);
    airbus_snr.get_network_ref = constant("AIRBUS-SNR");

    let mut aleop = source(
        "aleop",
        licence_ouverte_2(),
        "https://donnees.paysdelaloire.fr/data/pdl.zip",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/aleop-pdl-gtfs-rt-trip-update"),
            rt("https://proxy.transport.data.gouv.fr/resource/aleop-pdl-gtfs-rt-vehicle-position"),
            rt_polled("https://proxy.transport.data.gouv.fr/resource/aleop-pdl-gtfs-rt-alerts", 120_000),
        ],
    );
    aleop.exclude_scheduled = ExcludeScheduled::Always;
    aleop.mode = Mode::NoTu;
    aleop.gtfs.map_fare = Some(Box::new(|_| None));
    aleop.get_network_ref = Box::new(|journey, _, _| {
        Some(match journey {
            Some(journey) => journey.agency_id().replacen('_', "-", 1),
            None => "ALEOP".to_owned(),
        })
    });
    let digit = Regex::new(r"[0-9]").unwrap();
    aleop.get_vehicle_ref = Some(Box::new(move |vehicle, _| {
        let vehicle = vehicle?;
        aleop_vehicle_ref(vehicle.label.as_deref(), vehicle.license_plate.as_deref(), &digit)
    }));
    aleop.get_destination = Some(Box::new(|journey, _| Some(journey?.headsign()?.replacen('→', ">", 1))));

    let mut angers = source(
        "angers",
        odbl(),
        "https://chouette.enroute.mobi/api/v1/datas/Irigo/gtfs.zip",
        vec![
            rt("https://ara-api.enroute.mobi/irigo/gtfs/trip-updates"),
            rt("https://ara-api.enroute.mobi/irigo/gtfs/vehicle-positions"),
            rt_polled("https://notify.ratpdev.com/api/networks/RD%20ANGERS/alerts/gtfsrt", 120_000),
        ],
    );
    angers.mode = Mode::NoTu;
    angers.exclude_scheduled = ExcludeScheduled::Always;
    angers.gtfs.filter_trips = Some(Box::new(|view| ANGERS_ROUTES.contains(&&*view.route.id)));
    angers.map_vehicle_position = Some(Box::new(|vehicle, _| {
        let id = vehicle.vehicle.as_ref().and_then(|vehicle| vehicle.id.as_deref());
        let number = id.map(js_number).unwrap_or(f64::NAN);
        if number.is_nan() { None } else { Some(vehicle) }
    }));
    angers.get_network_ref = constant("IRIGO");

    let mut angers_sub = pysae("angers-sub", "irigo", None);
    angers_sub.get_network_ref = constant("IRIGO");
    angers_sub.get_vehicle_ref = Some(Box::new(|vehicle, _| {
        let label = vehicle?.label.as_deref()?.trim();
        let number = js_number(label);
        if number.is_nan() { None } else { Some(number_to_string(number)) }
    }));

    let mut brevibus = pysae("brevibus", "brevibus", odbl());
    brevibus.get_network_ref = constant("BREVIBUS");

    let mut cbus = source(
        "cbus",
        None,
        "https://gtfs-rt.infra-hubup.fr/cbus/current/revision/gtfs",
        vec![rt("https://gtfs-rt.infra-hubup.fr/cbus/realtime")],
    );
    cbus.mode = Mode::NoTu;
    cbus.exclude_scheduled = ExcludeScheduled::Always;
    cbus.map_vehicle_position = Some(Box::new(detach_hubup_service_trips));
    cbus.get_network_ref = constant("CBUS");
    label_vehicle_ref(&mut cbus);

    const CHOLET_KEY: &str = "0b0f0b6035007b7f1243311973401c294e6a0143";
    let mut cholet = source(
        "cholet",
        licence_ouverte_2(),
        &format!("https://app.mecatran.com/utw/ws/gtfsfeed/static/choletbus?apiKey={CHOLET_KEY}"),
        vec![
            rt(&format!("https://app.mecatran.com/utw/ws/gtfsfeed/realtime/choletbus?apiKey={CHOLET_KEY}")),
            rt_polled(
                &format!("https://app.mecatran.com/utw/ws/gtfsfeed/alerts/choletbus?apiKey={CHOLET_KEY}"),
                120_000,
            ),
        ],
    );
    cholet.get_network_ref = constant("CHOLETBUS");

    let mut fontelys = pysae("fontelys", "sovetours-navettes-fontelys", None);
    fontelys.get_network_ref = constant("FONTELYS");

    let mut guerande =
        source("guerande", odbl(), &tdg_resource(83762), vec![rt(&tdg_proxy("lila-presquile-cap-atlantique-gtfs-rt"))]);
    guerande.mode = Mode::NoTu;
    guerande.get_network_ref = constant("GUERANDE-ATLANTIQUE");
    guerande.get_vehicle_ref = Some(Box::new(|vehicle, _| {
        let vehicle = vehicle?;
        let number = vehicle.label.clone().or_else(|| vehicle.id.clone())?;
        if number.starts_with("u_") || number.starts_with("tablet") { None } else { Some(number) }
    }));

    let mut heoh = pysae("heoh", "heoh", None);
    heoh.get_network_ref = constant("HEOH");
    let mut illygo = pysae("illygo", "illygo", odbl());
    illygo.get_network_ref = constant("ILLYGO");

    let mut laval = source(
        "laval",
        odbl(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/rd-laval/exports/pan.zip",
        vec![rt("https://notify.ratpdev.com/api/networks/RD%20LAVAL/alerts/gtfsrt")],
    );
    laval.get_network_ref = constant("LAVAL");

    let mut maybus = zenbus("maybus", "maybus", None, odbl());
    maybus.get_network_ref = constant("MAYBUS");

    let mut pornic = pysae("pornic-agglo", "navettes_pornicagglo", None);
    pornic.get_network_ref = constant("PORNIC-AGGLO");

    let mut reso = source(
        "reso",
        odbl(),
        "https://gtfs-rt.infra-hubup.fr/reso/current/revision/gtfs",
        vec![rt("https://gtfs-rt.infra-hubup.fr/reso/realtime")],
    );
    reso.mode = Mode::NoTu;
    reso.exclude_scheduled = ExcludeScheduled::Always;
    reso.map_vehicle_position = Some(Box::new(detach_hubup_service_trips));
    reso.get_network_ref = constant("RESO");
    label_vehicle_ref(&mut reso);

    let mut roche = source(
        "roche-sur-yon",
        licence_ouverte_2(),
        "https://gtfs-rt.infra-hubup.fr/impulsyon/current/revision/gtfs",
        vec![
            rt("https://gtfs-rt.infra-hubup.fr/impulsyon/realtime"),
            rt_polled("https://proxy.transport.data.gouv.fr/resource/la-roche-sur-yon-ct-gtfs-rt-alerts", 120_000),
        ],
    );
    roche.mode = Mode::NoTu;
    roche.map_vehicle_position = Some(Box::new(detach_hubup_service_trips));
    roche.get_network_ref = constant("IMPULSYON");
    label_vehicle_ref(&mut roche);
    roche.get_destination = Some(last_served_stop_name());

    let mut saint_nazaire = source(
        "saint-nazaire",
        licence_ouverte_2(),
        "https://app.mecatran.com/utw/ws/gtfsfeed/static/stran-merge?apiKey=2e6071036d276153761f0c090b4a45420e047612&type=gtfs_stran",
        vec![],
    );
    saint_nazaire.get_network_ref = constant("SAINT-NAZAIRE");

    let mut saumur = pysae("saumur", "saumur", None);
    saumur.get_network_ref = constant("SAUMUR");
    saumur.get_destination = Some(Box::new(|journey, _| {
        let journey = journey?;
        match journey.headsign().and_then(|headsign| headsign.split_once(" - ")) {
            Some((_, destination)) => Some(destination.to_owned()),
            None => journey.last_served_stop_name(),
        }
    }));

    let mut yole = pysae("yole", "challans", licence_ouverte_2());
    yole.get_network_ref = constant("YOLE");

    Configuration {
        id: "pdl",
        compute_delay_ms: 30_000,
        sources: vec![
            airbus_nantes,
            airbus_snr,
            aleop,
            angers,
            angers_sub,
            brevibus,
            cbus,
            cholet,
            fontelys,
            guerande,
            heoh,
            illygo,
            laval,
            maybus,
            pornic,
            reso,
            roche,
            saint_nazaire,
            saumur,
            yole,
        ],
    }
}
