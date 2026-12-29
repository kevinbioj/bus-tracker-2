use indexmap::IndexMap;
use serde_json::{Value, json};

use super::compute::detour;
use super::support::{Realtime, SHAPES, at, base_files, cycle_at, import, options, scheduled_source, source_with};
use crate::config::shared::last_served_stop_name;
use crate::config::{ImportOptions, SourceOptions};
use crate::realtime::stop::RealtimeStop;
use crate::stop_areas::{build_manifests, realtime_served_calls};

#[test]
fn keeps_the_code_of_a_station_apart_from_those_of_its_platforms() {
    let gtfs = import(
        base_files(
            "route_id,service_id,trip_id,trip_headsign,direction_id,shape_id\nline:1,service,original,Terminus,0,shape:original\n",
            "trip_id,arrival_time,departure_time,stop_id,stop_sequence\noriginal,08:00:00,08:00:00,A1,1\noriginal,08:10:00,08:10:00,B1,2\noriginal,08:20:00,08:20:00,C,3\noriginal,08:30:00,08:30:00,D1,4\noriginal,08:40:00,08:40:00,D2,5\n",
            SHAPES,
            "UTC",
            "stop_id,stop_name,stop_lat,stop_lon,stop_code,location_type,parent_station\n\
             A,Coded station,0,0,100,1,\nA1,Coded station,0,0,101,0,A\n\
             B,Codeless station,0,0.01,,1,\nB1,Codeless station,0,0.01,201,0,B\n\
             C,Lone stop,0,0.02,300,0,\n\
             D1,Siblings,0,0.03,401,0,\nD2,Siblings,0,0.03,402,0,\n",
        ),
        &ImportOptions::default(),
    );
    let code_of = |name: &str| gtfs.stop_areas.values().find(|area| &*area.name == name).unwrap().code.as_deref();
    assert_eq!(code_of("Coded station"), Some("100"));
    assert_eq!(code_of("Codeless station"), None);
    assert_eq!(code_of("Lone stop"), Some("300"));
    assert_eq!(code_of("Siblings"), None);
}

const BRANCH_STOPS: &str = "stop_id,stop_name,stop_lat,stop_lon\nA,Start,0,0\nB,Middle,0,0.01\nE,Middle,0,0.01\nC,North,0,0.02\nD,South,0,0.03\n";

fn line_destinations(
    trips: &[(&str, &str, &str)],
    configure: impl FnOnce(&mut SourceOptions),
) -> IndexMap<String, Value> {
    let mut trip_rows = "route_id,service_id,trip_id,trip_headsign,direction_id\n".to_owned();
    let mut stop_times =
        "trip_id,arrival_time,departure_time,stop_id,stop_sequence,stop_headsign,pickup_type\n".to_owned();
    for (index, (service, headsign, calls)) in trips.iter().enumerate() {
        let (headsign, direction) = headsign.split_once('/').unwrap_or((headsign, "0"));
        trip_rows += &format!("line:1,{service},t{index},{headsign},{direction}\n");
        for (sequence, call) in calls.split(' ').enumerate() {
            let mut parts = call.split('/');
            let stop = parts.next().unwrap();
            let stop_headsign = parts.next().unwrap_or_default();
            let pickup = parts.next().unwrap_or("0");
            stop_times +=
                &format!("t{index},08:0{sequence}:00,08:0{sequence}:00,{stop},{sequence},{stop_headsign},{pickup}\n");
        }
    }
    let mut files = base_files(&trip_rows, &stop_times, SHAPES, "UTC", BRANCH_STOPS);
    let calendar = files.iter_mut().find(|(name, _)| *name == "calendar.txt").unwrap();
    calendar.1 += "past,1,1,1,1,1,1,1,20260101,20260201\n";
    let source = source_with(options(configure), import(files, &ImportOptions::default()), &[]);
    let st = source.state.lock().unwrap().gtfs.as_ref().unwrap().st.clone();
    build_manifests(&source, &st, &IndexMap::new(), &[], "provider", at("08:00:00"))
        .iter()
        .flat_map(|manifest| serde_json::to_value(manifest).unwrap()["stopPoints"].as_array().unwrap().clone())
        .map(|point| (point["ref"].as_str().unwrap().to_owned(), point["lineDestinations"].clone()))
        .collect()
}

fn on_line(destinations: &[&str]) -> Value {
    json!([{ "lineRef": "network:Line:linex1", "direction": "OUTBOUND", "destinations": destinations }])
}

#[test]
fn announces_the_destinations_of_each_line_at_a_platform_most_frequent_first() {
    let points = line_destinations(
        &[("service", "North", "A B C"), ("service", "South", "A B D"), ("service", "South", "A B D")],
        |_| {},
    );
    assert_eq!(points["network:StopPoint:A"], on_line(&["South", "North"]));
    assert_eq!(points["network:StopPoint:B"], on_line(&["South", "North"]));
}

#[test]
fn leaves_out_rare_and_expired_destinations() {
    let mut trips = vec![("service", "South", "A B D"); 11];
    trips.push(("service", "Depot", "A B"));
    trips.extend([("past", "North", "A B C"); 11]);
    assert_eq!(line_destinations(&trips, |_| {})["network:StopPoint:A"], on_line(&["South"]));
}

#[test]
fn ignores_calls_nobody_can_board() {
    let points = line_destinations(&[("service", "North", "A B//1 C"), ("service", "Start", "E A")], |_| {});
    assert_eq!(points["network:StopPoint:A"], on_line(&["North"]));
    assert_eq!(points["network:StopPoint:B"], json!([]));
    assert_eq!(points["network:StopPoint:E"], on_line(&["Start"]));
}

#[test]
fn names_a_destination_like_the_departures_of_the_platform() {
    let trips = [("service", "Headsign", "A/Via_north B C")];
    let points = line_destinations(&trips, |_| {});
    assert_eq!(points["network:StopPoint:A"], on_line(&["Via_north"]));
    assert_eq!(points["network:StopPoint:B"], on_line(&["Headsign"]));

    let points = line_destinations(&trips, |options| options.get_destination = Some(last_served_stop_name()));
    assert_eq!(points["network:StopPoint:A"], on_line(&["North"]));

    let points = line_destinations(&[("service", "", "A B C")], |_| {});
    assert_eq!(points["network:StopPoint:A"], on_line(&["North"]));
}

#[test]
fn separates_the_directions_of_a_line_leaving_from_the_same_platform() {
    let points = line_destinations(
        &[
            ("service", "North/1", "A B C"),
            ("service", "South/0", "A B D"),
            ("service", "North/1", "A B C"),
            ("service", "North/0", "A B C"),
        ],
        |_| {},
    );
    assert_eq!(
        points["network:StopPoint:A"],
        json!([
            { "lineRef": "network:Line:linex1", "direction": "OUTBOUND", "destinations": ["South"] },
            { "lineRef": "network:Line:linex1", "direction": "INBOUND", "destinations": ["North"] },
        ])
    );
}

#[test]
fn announces_the_destinations_of_a_temporary_stop() {
    let source = scheduled_source(|_| {});
    let mut modifications = detour(None);
    modifications.1.modifications[0].replacement_stops[0].stop_id = Some("TEMP".to_owned());
    let stop = RealtimeStop {
        id: "TEMP".to_owned(),
        name: "Temporary".to_owned(),
        latitude: 0.01,
        longitude: 0.01,
        platform_code: None,
        time_zone: None,
        parent_station_id: None,
    };
    let realtime = Realtime { trip_modifications: vec![modifications], stops: vec![stop], ..Default::default() };
    cycle_at(&source, "08:05:00", realtime);
    let now = at("08:05:00");
    let mut state = source.state.lock().unwrap();
    let served = realtime_served_calls(&source, &mut state, now);
    let st = state.gtfs.as_ref().unwrap().st.clone();
    let areas = state.realtime_stop_areas.clone();
    drop(state);
    let points: IndexMap<String, Value> = build_manifests(&source, &st, &areas, &served, "provider", now)
        .iter()
        .flat_map(|manifest| serde_json::to_value(manifest).unwrap()["stopPoints"].as_array().unwrap().clone())
        .map(|point| (point["ref"].as_str().unwrap().to_owned(), point))
        .collect();
    let replacement = &points["network:StopPoint:TEMP"];
    assert_eq!(replacement["temporary"], json!(true));
    assert_eq!(replacement["lineDestinations"], on_line(&["Terminus"]));
    assert_eq!(points["network:StopPoint:B"]["temporary"], Value::Null);
}
