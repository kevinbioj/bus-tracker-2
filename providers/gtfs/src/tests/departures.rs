use std::sync::Arc;

use super::support::*;
use crate::departures::{DepartureQuery, compute_journey_calls, compute_stop_departures};
use crate::realtime::rt::TripUpdate;

#[test]
fn tells_the_direction_of_each_departure() {
    let source = block_source(|_| {}, 600);
    let now = at("07:59:00");
    crate::util::time::TEST_NOW_MS.with(|cell| cell.set(Some(now)));
    let mut state = source.state.lock().unwrap();
    let area_id =
        state.gtfs.as_ref().unwrap().st.stop_areas.values().find(|area| &*area.name == "B").unwrap().id.clone();
    let query = DepartureQuery { stop_ref: None, line_refs: None, arrivals: false };

    let (departures, _) = compute_stop_departures(&source, &mut state, &area_id, now, &query);

    let directions: Vec<_> =
        departures.iter().map(|departure| (departure.destination.as_deref(), departure.direction)).collect();
    assert_eq!(directions, [(Some("Terminus C"), Some("OUTBOUND")), (Some("Terminus A"), Some("INBOUND"))]);
}

#[test]
fn tells_the_realtime_of_every_call() {
    let source = Arc::new(realtime_source(|_| {}));
    let trip_update = TripUpdate {
        timestamp: Some(secs("08:15:00") as u64),
        trip: descriptor("original"),
        stop_time_update: vec![delay_update("A", 1, 60), delay_update("B", 2, 120), delay_update("C", 3, 180)],
        ..Default::default()
    };
    // Suivie pour la première fois : ses arrêts déjà passés ne l'ont été dans aucune publication.
    cycle_at(&source, "08:15:00", Realtime { trip_updates: vec![trip_update], ..Default::default() });
    let expected: Vec<_> = compute_journey_calls(&[source], "network:ServiceJourney:original", "2026-05-18", false)
        .unwrap()
        .unwrap()
        .calls
        .into_iter()
        .map(|call| call.expected_time)
        .collect();
    let (a, b, c) = ("2026-05-18T08:01:00+00:00", "2026-05-18T08:12:00+00:00", "2026-05-18T08:23:00+00:00");

    assert_eq!(expected, [Some(a.to_owned()), Some(b.to_owned()), Some(c.to_owned())]);
}

#[test]
fn leaves_calls_without_realtime_to_the_schedule() {
    let source = Arc::new(realtime_source(|_| {}));
    cycle_at(&source, "08:15:00", Realtime { trip_updates: vec![delayed_trip_update(120)], ..Default::default() });

    let calls = compute_journey_calls(&[source], "network:ServiceJourney:original", "2026-05-18", false);
    let json = serde_json::to_value(calls.unwrap().unwrap().calls).unwrap();
    assert!(json[0].get("expectedTime").is_none(), "{json}");
    assert_eq!(json[0]["aimedTime"], "2026-05-18T08:00:00+00:00");
    assert_eq!(json[1]["expectedTime"], "2026-05-18T08:12:00+00:00");
}

#[test]
fn tells_the_arrival_only_where_it_differs_from_the_departure() {
    let source = Arc::new(realtime_source(|_| {}));
    let trip_update = TripUpdate {
        timestamp: Some(secs("08:05:00") as u64),
        trip: descriptor("original"),
        stop_time_update: vec![
            time_update("B", 2, Some("08:07:00"), Some("08:10:00")),
            time_update("C", 3, Some("08:20:00"), Some("08:25:00")),
        ],
        ..Default::default()
    };
    cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![trip_update], ..Default::default() });

    let calls = compute_journey_calls(&[source], "network:ServiceJourney:original", "2026-05-18", false)
        .unwrap()
        .unwrap()
        .calls;
    let arrivals: Vec<_> =
        calls.iter().map(|call| (call.aimed_arrival_time.as_deref(), call.expected_arrival_time.as_deref())).collect();
    let stop = (Some("2026-05-18T08:10:00+00:00"), Some("2026-05-18T08:07:00+00:00"));
    assert_eq!(arrivals, [(None, None), stop, (None, None)]);
    assert_eq!(calls[2].expected_time.as_deref(), Some("2026-05-18T08:20:00+00:00"));
}
