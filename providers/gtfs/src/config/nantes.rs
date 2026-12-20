use std::collections::HashMap;

use super::shared::{after_last, constant, env_or_undefined, last_served_stop_name, licence_ouverte_2, zenbus};
use super::{Configuration, ExcludeScheduled, RealtimeResource, SourceOptions};

const EXCLUDED_LINES: &[&str] = &[
    "27", "28", "33", "40", "42", "47", "59", "60", "66", "67", "71", "75", "77", "78", "79", "80", "81", "87", "88",
    "89", "95", "96", "101", "102", "105", "107", "108", "109", "117", "118", "119", "128", "129", "131", "135", "138",
    "141", "149", "157", "158", "179", "E1", "E4", "E5", "E8", "N1", "N2", "LCE", "LCN", "LCO", "93", "91",
];

const ZENBUS_VEHICLES: &[(&str, &str)] = &[
    ("4885658863665152", "1006"),
    ("4865174679846912", "1007"),
    ("4820935575076864", "1008"),
    ("6490944494895104", "1045"),
    ("911500002", "1049"),
    ("5138349385842688", "1050"),
    ("4890796839927808", "1052"),
    ("4915944330625024", "1053"),
    ("5200553242001408", "1054"),
    ("5138498984083456", "1055"),
    ("5072728132419584", "1056"),
    ("5132913748213760", "1057"),
    ("4867052192923648", "1058"),
    ("4863123157680128", "1059"),
    ("5132112334159872", "1060"),
    ("895000002", "1061"),
    ("5122400943341568", "1062"),
    ("904980019", "1063"),
    ("892980002", "1064"),
    ("5483199147802624", "1071"),
    ("880900025", "1073"),
    ("897200002", "1074"),
    ("905030002", "1080"),
    ("884990002", "1081"),
    ("883370002", "1082"),
    ("4925107238600704", "1083"),
    ("885170002", "1084"),
    ("909310002", "1085"),
    ("5182534931447808", "1086"),
    ("892890033", "1087"),
    ("901640003", "1088"),
    ("5943247456174080", "1089"),
    ("900880003", "1090"),
    ("882910002", "1091"),
    ("5130500127588352", "1092"),
    ("4826052418338816", "1093"),
    ("5088398328987648", "1094"),
    ("4848286935547904", "1095"),
    ("6032212800569344", "1096"),
    ("5993359318450176", "1097"),
    ("5095547666956288", "1098"),
    ("886860002", "1100"),
    ("4921209924878336", "1101"),
    ("900940030", "1102"),
    ("4911918094483456", "1103"),
    ("4807134115004416", "1104"),
    ("912870002", "1105"),
    ("5173084644442112", "1106"),
    ("6015853221904384", "1107"),
    ("5193131202969600", "1108"),
    ("892890034", "1109"),
    ("4808773718769664", "1110"),
    ("5201965212499968", "1111"),
    ("6267566504804352", "1112"),
    ("4912837504794624", "1113"),
    ("912900002", "1130"),
    ("5171109932564480", "1131"),
];

fn is_excluded(line: &str) -> bool {
    EXCLUDED_LINES.contains(&line)
}

pub fn configuration() -> Configuration {
    let mut nantes = SourceOptions::new("nantes", "https://gtfs.bus-tracker.fr/naolib.zip");
    nantes.license = licence_ouverte_2();
    nantes.realtime_resources = vec![
        RealtimeResource::polled(
            &format!(
                "https://api.okina.fr/gateway/semgtfsrt/realtime/trip-updates/NAOLIBORG?api-key={}",
                env_or_undefined("GRAVITEE_NAOLIBORG_API_KEY")
            ),
            60_000,
        ),
        RealtimeResource::polled("https://proxy.transport.data.gouv.fr/resource/naolib-nantes-gtfs-rt-alerts", 120_000),
    ];
    nantes.exclude_scheduled = ExcludeScheduled::When(Box::new(|_, route| is_excluded(&route.name)));
    nantes.get_network_ref = constant("NAOLIB");
    nantes.get_vehicle_ref = Some(Box::new(|_, _| None));
    nantes.get_destination = Some(last_served_stop_name());
    nantes.is_valid_journey = Some(Box::new(|journey| match &journey.line {
        Some(line) => !is_excluded(&line.number),
        None => true,
    }));
    nantes.map_line_ref = Some(Box::new(|line_ref| after_last(line_ref, ":")));
    nantes.map_stop_ref = Some(Box::new(|stop_ref| after_last(stop_ref, ":")));
    nantes.map_trip_ref = Some(Box::new(|trip_ref| after_last(trip_ref, ":")));
    nantes.map_trip_update = Some(Box::new(|mut trip_update, _| {
        let trip_id = trip_update.trip.trip_id.as_deref().unwrap_or("undefined");
        let rest: Vec<&str> = trip_id.split(':').skip(2).collect();
        trip_update.trip.trip_id = Some(format!("FR_NAOLIB:VehicleJourney:{}", rest.join(":").trim()));
        trip_update.vehicle = None;
        Some(trip_update)
    }));

    let vehicles: HashMap<&'static str, &'static str> = ZENBUS_VEHICLES.iter().copied().collect();
    let mut zenbus_source = zenbus("nantes-zenbus", "tan", Some(vehicles));
    zenbus_source.exclude_scheduled = ExcludeScheduled::Never;
    zenbus_source.get_network_ref = constant("NAOLIB");
    zenbus_source.get_destination = Some(last_served_stop_name());

    Configuration {
        id: "nantes",
        compute_delay_ms: 15_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![nantes, zenbus_source],
    }
}
