use super::support::*;
use crate::departures::{DepartureQuery, compute_stop_departures};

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
