use super::shared::{constant, licence_mobilites, pysae, zenbus};
use super::{Configuration, RealtimeResource, SourceOptions};
use crate::model::gtfs::RouteType;
use crate::model::journey::CallStatus;

const GPSO_VEHICLES: [(&str, &str); 54] = [
    ("887490002", "0066"),
    ("30020052", "0067"),
    ("222640001", "0068"),
    ("886400002", "0483"),
    ("218410002", "0487"),
    ("214760001", "0488"),
    ("240420002", "0529"),
    ("226790001", "0821"),
    ("258800001", "0822"),
    ("4850028595118080", "FP-512-DA"),
    ("4841539260907520", "GPSO"),
    ("4800526144241664", "GPSO1"),
    ("5072692766048256", "GPSO2"),
    ("5140275284410368", "GPSO3"),
    ("4882727657537536", "GPSO4"),
    ("4795453532012544", "4691"),
    ("4814582376824832", "4692"),
    ("4876907842633728", "4693"),
    ("4914338226765824", "4694"),
    ("5989766362300416", "4695"),
    ("4804529737433088", "4696"),
    ("5458601253535744", "4698"),
    ("5940482283667456", "TIM1"),
    ("4816275923533824", "SUBB1"),
    ("4896201519398912", "SUBB2"),
    ("5989584228843520", "SUBB3"),
    ("5398041828786176", "SUBB4"),
    ("4915080173977600", "SUBB5"),
    ("6585539468722176", "SUBB6"),
    ("4900391534723072", "SUBB7"),
    ("4889649527914496", "SUBB8"),
    ("4807015288274944", "SUBB9"),
    ("4863724459393024", "SUBB10"),
    ("6193841801527296", "SUBB11"),
    ("4905397247803392", "SUBB12"),
    ("4800948663746560", "SUBB13"),
    ("5382699066851328", "SUBB14"),
    ("6560930514075648", "SUBB15"),
    ("4879396186882048", "SUBB16"),
    ("4839766943072256", "SUBB17"),
    ("4869719508123648", "SUBB18"),
    ("5986705931763712", "SUBB19"),
    ("4787186980356096", "SUBB20"),
    ("4826700612370432", "SUBB21"),
    ("4871697791451136", "TUVIM1"),
    ("4886291150798848", "TUVIM2"),
    ("4879949363150848", "TUVIM3"),
    ("4806754262056960", "TUVIM4"),
    ("4904152363696128", "TUVIM5"),
    ("4842729700851712", "TUVIM6"),
    ("4831213215809536", "RESERVE1"),
    ("4802336712032256", "ELEC6"),
    ("4841829722750976", "ELEC7"),
    ("5383910245531648", "ELEC8"),
];

fn idfm_trip_filter(view: &mut super::TripFilterView) -> bool {
    let remap = |agency: &mut Box<str>, from: &str, to: &str| {
        if &**agency == from {
            *agency = Box::from(to);
        }
    };
    remap(view.agency_id, "IDFM:Operator_1055", "IDFM:1096");
    remap(view.agency_id, "IDFM:Operator_1041", "IDFM:1086");
    remap(view.agency_id, "IDFM:Operator_1004", "IDFM:1047");
    remap(view.agency_id, "IDFM:Operator_1032", "IDFM:1065");
    if &*view.route.name == "TER" {
        return false;
    }
    if matches!(&**view.agency_id, "IDFM:885" | "IDFM:1088") {
        return false;
    }
    remap(view.agency_id, "IDFM:Operator_1010", "IDFM:1051");
    remap(view.agency_id, "IDFM:Operator_1039", "IDFM:1083");
    if matches!(&**view.agency_id, "IDFM:Operator_334" | "IDFM:1064") {
        return false;
    }
    if &**view.agency_id == "IDFM:1051" && matches!(&*view.route.id, "IDFM:C00275" | "IDFM:C02805") {
        return false;
    }
    if &**view.agency_id == "IDFM:1054" && &*view.route.id == "IDFM:C02629" {
        return false;
    }
    true
}

pub fn configuration() -> Configuration {
    const CDG_TOKEN: &str = "KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY";
    let mut cdg = SourceOptions::new(
        "cdg-express",
        &format!("https://transport.data.gouv.fr/resources/84347/download?token={CDG_TOKEN}"),
    );
    cdg.realtime_resources = ["trip-update", "vehicle-position", "service-alert"]
        .iter()
        .map(|kind| {
            RealtimeResource::new(&format!(
                "https://proxy.transport.data.gouv.fr/resource/cdg-express-gtfs-rt-{kind}?token={CDG_TOKEN}"
            ))
        })
        .collect();
    cdg.get_network_ref = constant("CDG-EXPRESS");
    cdg.get_vehicle_ref = Some(Box::new(|vehicle, _| vehicle?.label.clone()));

    let mut idfm = SourceOptions::new("idfm", "http://gtfsidfm.clarifygdps.com/gtfs");
    idfm.license = licence_mobilites();
    idfm.realtime_resources = vec![
        RealtimeResource::polled("http://gtfsidfm.clarifygdps.com/gtfs-rt-trips-idfm", 60_000),
        RealtimeResource::polled("http://gtfsidfm.clarifygdps.com/gtfs-rt-alerts-idfm", 120_000),
    ];
    idfm.append_trip_update_information = true;
    idfm.publish_unserved_platforms =
        Some(Box::new(|gtfs, area| area.stops.iter().any(|&stop| gtfs.stop(stop).id.contains(":monomodalStopPlace:"))));
    idfm.gtfs.always_compute_shape_dist_traveled = true;
    idfm.gtfs.filter_trips = Some(Box::new(idfm_trip_filter));
    idfm.get_ahead_time = Some(Box::new(|journey| {
        if journey.is_some_and(|journey| journey.route_type() == RouteType::Rail) { 300.0 } else { 60.0 }
    }));
    idfm.get_network_ref = Box::new(|journey, _, _| {
        let journey = journey?;
        let route = journey.route();
        let agency = journey.agency_id();
        if route.route_type == RouteType::Rail && agency == "IDFM:71" {
            return Some("IDFM-RER".to_owned());
        }
        if matches!(agency, "IDFM:1046" | "IDFM:1101") {
            return Some("IDFM-TRANSILIEN".to_owned());
        }
        if matches!(route.route_type, RouteType::Subway | RouteType::Funicular)
            || matches!(&*route.id, "IDFM:C01388" | "IDFM:C00563")
        {
            return Some("IDFM-METRO".to_owned());
        }
        if matches!(route.route_type, RouteType::Tramway | RouteType::Gondola) {
            return Some("IDFM-TRAMWAY".to_owned());
        }
        Some(agency.to_owned())
    });
    idfm.get_vehicle_ref = Some(Box::new(|_, _| None));
    idfm.get_mission_code = Some(Box::new(|journey, _| {
        let journey = journey?;
        if !matches!(journey.agency_id(), "IDFM:71" | "IDFM:1046") || journey.route_type() != RouteType::Rail {
            return None;
        }
        let trip = journey.trip();
        if matches!(&*journey.route().id, "IDFM:C01742" | "IDFM:C01743") {
            return trip.short_name.as_deref().or(trip.headsign.as_deref()).map(str::to_owned);
        }
        trip.headsign.as_deref().map(str::to_owned)
    }));
    idfm.get_destination = Some(Box::new(|journey, _| {
        let journey = journey?;
        let calls = journey.calls();
        if matches!(journey.agency_id(), "IDFM:71" | "IDFM:1046") {
            return calls.last().map(|call| journey.stop_name(call));
        }
        calls.iter().rev().find(|call| call.status != CallStatus::Skipped).map(|call| journey.stop_name(call))
    }));

    let mut gpso = zenbus("gpso", "gpso-rt", Some(GPSO_VEHICLES.into_iter().collect()));
    gpso.get_network_ref = constant("IDFMx1088");
    let mut saclay = zenbus("saclay", "caee", None);
    saclay.get_network_ref = constant("IDFMx885");
    let mut clichy = pysae("clichy", "clichy");
    clichy.get_network_ref = constant("CLICHY");
    let mut houilles = pysae("houilles", "keolis-ph48");
    houilles.map_line_ref = Some(Box::new(|line_ref| format!("KEOLIS-PH48_{line_ref}")));
    houilles.get_network_ref = constant("IDFMx1054");
    houilles.get_operator_ref = Some(Box::new(|_, _| Some("KEOLIS-PH48".to_owned())));
    let mut ksoe = pysae("keolis-seine-oise-est", "keolis-seine-oise-est-8Bw7");
    ksoe.map_line_ref = Some(Box::new(|line_ref| format!("KSOE_{line_ref}")));
    ksoe.get_network_ref = constant("IDFMx1051");
    ksoe.get_operator_ref = Some(Box::new(|_, _| Some("KSOE".to_owned())));
    let mut vallee_sud = pysae("transdev-vallee-sud", "Transdev-Cr92");
    vallee_sud.get_network_ref = constant("IDFMx1064");

    Configuration {
        id: "idf",
        compute_delay_ms: 30_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![cdg, idfm, gpso, saclay, clichy, houilles, ksoe, vallee_sud],
    }
}
