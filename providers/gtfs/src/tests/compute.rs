use std::sync::Arc;

use super::support::*;
use crate::model::rt::{
    Modification, ModifiedTripSelector, ReplacementStop, SelectedTrips, StopSelector, StopTimeProperties,
    TripDescriptor, TripModifications, TripProperties, TripUpdate, schedule_relationship,
};
use crate::model::shape::Shape;

#[test]
fn publishes_scheduled_platforms_on_realtime_vehicle_positions() {
    let source = realtime_source(|_| {});
    let mut position = vehicle_position("08:12:00", 0.01);
    position.current_stop_sequence = Some(2);
    let result = cycle_at(&source, "08:12:00", Realtime { vehicle_positions: vec![position], ..Default::default() });
    assert_eq!(result.journeys.len(), 1);
    let calls = result.journeys[0].calls.as_ref().unwrap();
    assert_eq!(calls.iter().map(|call| call.stop_name.as_str()).collect::<Vec<_>>(), ["B", "C"]);
    assert_eq!(calls.iter().map(|call| call.platform_name.clone().unwrap()).collect::<Vec<_>>(), ["2", "3"]);
}

#[test]
fn does_not_move_a_journey_backwards_when_its_delay_increases() {
    let source = realtime_source(|_| {});
    let first =
        cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![delayed_trip_update(120)], ..Default::default() });
    let second =
        cycle_at(&source, "08:05:30", Realtime { trip_updates: vec![delayed_trip_update(300)], ..Default::default() });
    let first_distance = first.journeys[0].position.distance_traveled.unwrap();
    assert!((first_distance - 416.67).abs() < 0.05, "{first_distance}");
    assert_eq!(second.journeys[0].position.distance_traveled, Some(first_distance));
}

#[test]
fn publishes_a_journey_one_last_time_at_its_terminus() {
    let source = scheduled_source(|_| {});
    let before = cycle_at(&source, "08:19:45", Realtime::default());
    assert_eq!(before.journeys.len(), 1);
    assert!(!before.journeys[0].position.at_stop);
    assert_eq!(before.journeys[0].position.distance_traveled, Some(1975.0));

    let last = cycle_at(&source, "08:20:15", Realtime::default());
    assert_eq!(last.journeys.len(), 1);
    let position = &last.journeys[0].position;
    assert_eq!((position.latitude, position.longitude, position.at_stop), (0.0, 0.02, true));
    assert_eq!(position.distance_traveled, Some(2000.0));
    assert_eq!(position.recorded_at, "2026-05-18T08:20:00+00:00");
    assert_eq!(calls_of(&last), ["C:SCHEDULED"]);

    assert!(cycle_at(&source, "08:20:45", Realtime::default()).journeys.is_empty());
}

#[test]
fn publishes_nothing_at_the_first_cycle_after_the_terminus() {
    assert!(cycle_at(&scheduled_source(|_| {}), "08:20:15", Realtime::default()).journeys.is_empty());
}

#[test]
fn does_not_resurrect_journeys_ended_during_a_long_interruption() {
    let source = scheduled_source(|_| {});
    cycle_at(&source, "08:15:00", Realtime::default());
    assert!(cycle_at(&source, "08:25:00", Realtime::default()).journeys.is_empty());
}

#[test]
fn lets_the_next_block_journey_take_over_before_the_final_publication() {
    let source = block_source(|options| options.get_ahead_time = Some(Box::new(|_| 300.0)), 120);
    assert_eq!(journey_refs(&cycle_at(&source, "08:19:45", Realtime::default())), ["network:ServiceJourney:t1"]);
    assert_eq!(journey_refs(&cycle_at(&source, "08:20:15", Realtime::default())), ["network:ServiceJourney:t2"]);
}

#[test]
fn does_not_publish_the_first_block_journey_before_its_time() {
    assert!(cycle_at(&block_source(|_| {}, 120), "07:50:00", Realtime::default()).journeys.is_empty());
}

#[test]
fn lets_the_running_block_journey_go_before_the_awaited_one() {
    let result = cycle_at(&block_source(|_| {}, 120), "08:10:00", Realtime::default());
    assert_eq!(journey_refs(&result), ["network:ServiceJourney:t1"]);
}

#[test]
fn restores_a_skipped_stop_as_soon_as_the_trip_update_leaves_the_feed() {
    let source = scheduled_source(|options| options.trip_update_ttl_ms = Some(0));
    let skipped = cycle_at(
        &source,
        "08:02:00",
        Realtime { trip_updates: vec![skipped_trip_update("08:02:00")], ..Default::default() },
    );
    assert_eq!(status_of_b(&skipped), Some("SKIPPED"));
    assert_eq!(status_of_b(&cycle_at(&source, "08:03:00", Realtime::default())), Some("SCHEDULED"));
}

#[test]
fn expires_nothing_during_a_cycle_where_a_feed_failed() {
    let source = scheduled_source(|options| options.trip_update_ttl_ms = Some(0));
    cycle_at(
        &source,
        "08:02:00",
        Realtime { trip_updates: vec![skipped_trip_update("08:02:00")], ..Default::default() },
    );
    let failed = cycle_at(&source, "08:03:00", Realtime { failed_feed_count: 1, ..Default::default() });
    assert_eq!(status_of_b(&failed), Some("SKIPPED"));
    assert_eq!(status_of_b(&cycle_at(&source, "08:04:00", Realtime::default())), Some("SCHEDULED"));
}

#[test]
fn restores_scheduled_times_and_bounds() {
    let source = scheduled_source(|options| options.trip_update_ttl_ms = Some(0));
    cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![delayed_trip_update(300)], ..Default::default() });
    assert_eq!(journey_of(&source, "original"), (true, at("08:25:00")));
    let restored = cycle_at(&source, "08:06:00", Realtime::default());
    assert_eq!(journey_of(&source, "original"), (false, at("08:20:00")));
    assert!(restored.journeys[0].calls.as_ref().unwrap().iter().all(|call| call.expected_time.is_none()));
}

fn frozen() -> Realtime {
    Realtime {
        vehicle_positions: vec![vehicle_position("08:05:00", 0.005)],
        trip_updates: vec![delayed_trip_update(300)],
        ..Default::default()
    }
}

#[test]
fn publishes_a_frozen_position_until_its_maximum_age() {
    let source = scheduled_source(|options| options.max_vehicle_position_age_ms = Some(600_000));
    let result = cycle_at(&source, "08:14:00", frozen());
    assert_eq!((result.journeys[0].position.kind, result.journeys[0].position.longitude), ("GPS", 0.005f32 as f64));
}

#[test]
fn drops_a_frozen_position_and_falls_back_to_the_schedule() {
    let source = scheduled_source(|options| options.max_vehicle_position_age_ms = Some(600_000));
    let result = cycle_at(&source, "08:16:00", frozen());
    assert!(!journey_of(&source, "original").0);
    assert_eq!(result.journeys.len(), 1);
    assert_eq!(result.journeys[0].position.kind, "COMPUTED");
    assert!(result.journeys[0].calls.as_ref().unwrap().iter().all(|call| call.expected_time.is_none()));
}

#[test]
fn hides_a_frozen_vehicle_when_the_schedule_is_not_published() {
    let source = scheduled_source(|options| {
        options.max_vehicle_position_age_ms = Some(600_000);
        options.exclude_scheduled = crate::config::ExcludeScheduled::Always;
    });
    assert!(cycle_at(&source, "08:16:00", frozen()).journeys.is_empty());
}

fn non_commercial() -> Realtime {
    let trip = TripDescriptor { route_id: Some("line:1".to_owned()), ..Default::default() };
    Realtime {
        trip_updates: vec![TripUpdate {
            timestamp: Some(secs("08:05:00") as u64),
            trip: trip.clone(),
            vehicle: vehicle("vehicle:1"),
            trip_properties: Some(TripProperties {
                trip_headsign: Some("Non commercial".to_owned()),
                ..Default::default()
            }),
            ..Default::default()
        }],
        vehicle_positions: vec![{
            let mut position = vehicle_position("08:05:00", 0.005);
            position.trip = Some(trip);
            position
        }],
        ..Default::default()
    }
}

#[test]
fn detaches_a_non_commercial_vehicle_from_its_line() {
    let source = scheduled_source(|options| {
        options.exclude_scheduled = crate::config::ExcludeScheduled::Always;
        options.is_non_commercial_trip_update = Some(Box::new(|trip_update| {
            trip_update.trip_properties.as_ref().and_then(|properties| properties.trip_headsign.as_deref())
                == Some("Non commercial")
        }));
    });
    let result = cycle_at(&source, "08:06:00", non_commercial());
    assert_eq!(result.journeys.len(), 1);
    assert!(result.journeys[0].line.is_none());
    assert_eq!(result.journeys[0].destination.as_deref(), Some("Non commercial"));
    assert_eq!(result.journeys[0].position.kind, "GPS");
}

#[test]
fn keeps_the_line_without_the_non_commercial_option() {
    let source = scheduled_source(|options| options.exclude_scheduled = crate::config::ExcludeScheduled::Always);
    assert!(cycle_at(&source, "08:06:00", non_commercial()).journeys[0].line.is_some());
}

#[test]
fn removes_a_realtime_journey_whose_trip_update_expired() {
    let source = realtime_source(|options| options.trip_update_ttl_ms = Some(0));
    let tracked =
        cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![delayed_trip_update(300)], ..Default::default() });
    assert_eq!(tracked.journeys.len(), 1);
    assert!(cycle_at(&source, "08:06:00", Realtime::default()).journeys.is_empty());
    assert_eq!(journey_count(&source), 0);
}

#[test]
fn removes_a_journey_no_position_designates_anymore() {
    let source = realtime_source(|_| {});
    let tracked = cycle_at(
        &source,
        "08:05:00",
        Realtime { vehicle_positions: vec![vehicle_position("08:05:00", 0.005)], ..Default::default() },
    );
    assert_eq!(tracked.journeys.len(), 1);
    let mut released = vehicle_position("08:06:00", 0.005);
    released.trip = None;
    let result = cycle_at(&source, "08:06:00", Realtime { vehicle_positions: vec![released], ..Default::default() });
    assert!(result.journeys.iter().all(|journey| journey.journey_ref.is_none()));
    assert_eq!(journey_count(&source), 0);
}

fn detour(shape_id: Option<&str>) -> (String, TripModifications) {
    (
        "detour:1".to_owned(),
        TripModifications {
            service_dates: vec!["20260518".to_owned()],
            selected_trips: vec![SelectedTrips {
                trip_ids: vec!["original".to_owned()],
                shape_id: shape_id.map(str::to_owned),
            }],
            modifications: vec![Modification {
                start_stop_selector: Some(StopSelector { stop_sequence: Some(2), stop_id: None }),
                end_stop_selector: Some(StopSelector { stop_sequence: Some(2), stop_id: None }),
                replacement_stops: vec![ReplacementStop {
                    stop_id: Some("X".to_owned()),
                    travel_time_to_stop: Some(12 * 60),
                }],
                ..Default::default()
            }],
            ..Default::default()
        },
    )
}

fn detour_shape() -> Vec<Arc<Shape>> {
    vec![Arc::new(Shape::new(
        Arc::from("shape:detour"),
        vec![0.0, 0.0, 0.0, 0.01, 0.01, 1500.0, 0.0, 0.02, 3000.0],
        false,
    ))]
}

#[test]
fn inserts_the_detour_stop_and_keeps_the_replaced_one() {
    let source = scheduled_source(|_| {});
    let result =
        cycle_at(&source, "08:05:00", Realtime { trip_modifications: vec![detour(None)], ..Default::default() });
    assert_eq!(calls_of(&result), ["B:SKIPPED", "Replacement:UNSCHEDULED", "C:SCHEDULED"]);
    let orders: Vec<u32> = result.journeys[0].calls.as_ref().unwrap().iter().map(|call| call.stop_order).collect();
    assert_eq!(orders, [2, 3, 4]);
}

#[test]
fn publishes_the_replacement_and_cancelled_paths_of_a_detour() {
    let source = scheduled_source(|_| {});
    let result = cycle_at(
        &source,
        "08:05:00",
        Realtime {
            trip_modifications: vec![detour(Some("shape:detour"))],
            shapes: detour_shape(),
            ..Default::default()
        },
    );
    assert_eq!(result.journeys[0].path_ref.as_deref(), Some("network:RoutePath:test:shapexdetour"));
    let paths: Vec<&str> = result.paths.iter().map(|(reference, _)| reference.as_str()).collect();
    assert_eq!(paths, ["network:RoutePath:test:shapexdetour", "network:CancelledPath:test:original:2026-05-18"]);
    assert_eq!(
        result.journeys[0].cancelled_path_ref.as_deref(),
        Some("network:CancelledPath:test:original:2026-05-18")
    );
}

#[test]
fn publishes_no_cancelled_path_without_a_detour_shape() {
    let source = scheduled_source(|_| {});
    let result = cycle_at(
        &source,
        "08:05:00",
        Realtime { trip_modifications: vec![detour(None)], shapes: detour_shape(), ..Default::default() },
    );
    assert!(result.journeys[0].cancelled_path_ref.is_none());
    let paths: Vec<&str> = result.paths.iter().map(|(reference, _)| reference.as_str()).collect();
    assert_eq!(paths, ["network:RoutePath:test:shapexoriginal"]);
}

#[test]
fn restores_the_scheduled_service_once_the_detour_leaves_the_feed() {
    let source = scheduled_source(|_| {});
    cycle_at(&source, "08:05:00", Realtime { trip_modifications: vec![detour(None)], ..Default::default() });
    assert_eq!(calls_of(&cycle_at(&source, "08:05:30", Realtime::default())), ["B:SCHEDULED", "C:SCHEDULED"]);
}

#[test]
fn keeps_the_detour_during_a_cycle_where_a_feed_failed() {
    let source = scheduled_source(|_| {});
    cycle_at(&source, "08:05:00", Realtime { trip_modifications: vec![detour(None)], ..Default::default() });
    let result = cycle_at(&source, "08:06:00", Realtime { failed_feed_count: 1, ..Default::default() });
    assert_eq!(calls_of(&result), ["B:SKIPPED", "Replacement:UNSCHEDULED", "C:SCHEDULED"]);
}

#[test]
fn applies_a_modified_trip_update_on_the_detour_numbering() {
    let source = scheduled_source(|_| {});
    let trip_update = TripUpdate {
        timestamp: Some(secs("08:05:00") as u64),
        trip: TripDescriptor {
            modified_trip: Some(ModifiedTripSelector {
                modifications_id: Some("detour:1".to_owned()),
                affected_trip_id: Some("original".to_owned()),
                ..Default::default()
            }),
            ..Default::default()
        },
        stop_time_update: vec![delay_update("X", 3, 120)],
        ..Default::default()
    };
    let result = cycle_at(
        &source,
        "08:05:00",
        Realtime { trip_modifications: vec![detour(None)], trip_updates: vec![trip_update], ..Default::default() },
    );
    let calls = result.journeys[0].calls.as_ref().unwrap();
    let replacement = calls.iter().find(|call| call.stop_name == "Replacement").unwrap();
    assert_eq!(replacement.call_status, "UNSCHEDULED");
    assert_eq!(replacement.expected_time.as_deref(), Some("2026-05-18T08:14:00+00:00"));
}

#[test]
fn signals_a_realtime_stop_of_the_same_station_as_temporary() {
    let source = scheduled_source(|_| {});
    let station = {
        let state = source.state.lock().unwrap();
        let st = &state.gtfs.as_ref().unwrap().st;
        st.stop_areas
            .values()
            .find(|area| area.stops.iter().any(|&stop| &*st.stop(stop).id == "B"))
            .unwrap()
            .id
            .to_string()
    };
    let mut modifications = detour(None);
    modifications.1.modifications[0].replacement_stops[0].stop_id = Some("RT".to_owned());
    let stops = vec![crate::model::realtime_stop::RealtimeStop {
        id: "RT".to_owned(),
        name: "B (provisoire)".to_owned(),
        latitude: 0.001,
        longitude: 0.01,
        platform_code: None,
        time_zone: None,
        parent_station_id: Some(station.clone()),
    }];
    let result = cycle_at(
        &source,
        "08:05:00",
        Realtime { trip_modifications: vec![modifications], stops, ..Default::default() },
    );
    let calls = result.journeys[0].calls.as_ref().unwrap();
    let temporary = calls.iter().find(|call| call.stop_name == "B (provisoire)").unwrap();
    assert_eq!(temporary.temporary, Some(true));
    let state = source.state.lock().unwrap();
    assert!(state.realtime_stop_areas.contains_key(station.as_str()));
}

fn new_trip_update(configure: impl FnOnce(&mut TripUpdate)) -> TripUpdate {
    let mut trip_update = TripUpdate {
        timestamp: Some(secs("08:05:00") as u64),
        trip: TripDescriptor {
            trip_id: Some("extra".to_owned()),
            route_id: Some("line:1".to_owned()),
            start_date: Some("2026-05-18".to_owned()),
            schedule_relationship: Some(schedule_relationship::NEW),
            ..Default::default()
        },
        vehicle: vehicle("vehicle:9"),
        stop_time_update: vec![
            time_update("A", 1, None, Some("08:00:00")),
            time_update("X", 2, Some("08:10:00"), None),
            time_update("C", 3, Some("08:20:00"), None),
        ],
        ..Default::default()
    };
    configure(&mut trip_update);
    trip_update
}

#[test]
fn publishes_a_new_trip_without_shape_matching() {
    let source = realtime_source(|_| {});
    let result =
        cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![new_trip_update(|_| {})], ..Default::default() });
    assert_eq!(result.journeys.len(), 1);
    assert_eq!(result.journeys[0].id, "network::VehicleTracking:vehiclex9");
    assert!(result.journeys[0].path_ref.is_none());
    assert_eq!(calls_of(&result), ["Replacement:UNSCHEDULED", "C:UNSCHEDULED"]);
}

#[test]
fn follows_the_shape_a_new_trip_declares() {
    let source = realtime_source(|_| {});
    let trip_update = new_trip_update(|trip_update| {
        trip_update.trip_properties =
            Some(TripProperties { shape_id: Some("shape:detour".to_owned()), ..Default::default() })
    });
    let result = cycle_at(
        &source,
        "08:05:00",
        Realtime { trip_updates: vec![trip_update], shapes: detour_shape(), ..Default::default() },
    );
    assert_eq!(result.journeys[0].path_ref.as_deref(), Some("network:RoutePath:test:shapexdetour"));
    assert!(!result.journeys[0].position.at_stop);
    assert!(result.journeys[0].position.distance_traveled.unwrap() > 0.0);
}

fn shifted(minutes: i64) -> TripUpdate {
    new_trip_update(|trip_update| {
        trip_update.stop_time_update = ["A", "B", "C"]
            .iter()
            .enumerate()
            .map(|(index, stop)| crate::model::rt::StopTimeUpdate {
                stop_id: Some((*stop).to_owned()),
                stop_sequence: Some(index as u32 + 1),
                arrival: Some(crate::model::rt::StopTimeEvent {
                    delay: None,
                    time: Some(secs("08:00:00") + (index as i64 * 10 + minutes) * 60),
                }),
                ..Default::default()
            })
            .collect();
    })
}

#[test]
fn matches_added_trips_within_fifteen_minutes_of_the_schedule() {
    let near = cycle_at(
        &realtime_source(|options| options.added_trip_shape_matching = true),
        "08:20:00",
        Realtime { trip_updates: vec![shifted(14)], ..Default::default() },
    );
    assert_eq!(near.journeys[0].path_ref.as_deref(), Some("network:RoutePath:test:shapexoriginal"));
    let far = cycle_at(
        &realtime_source(|options| options.added_trip_shape_matching = true),
        "08:20:00",
        Realtime { trip_updates: vec![shifted(16)], ..Default::default() },
    );
    assert!(far.journeys[0].path_ref.is_none());
}

#[test]
fn hides_an_added_trip_the_configuration_did_not_ask_for() {
    let source = realtime_source(|_| {});
    let trip_update =
        new_trip_update(|trip_update| trip_update.trip.schedule_relationship = Some(schedule_relationship::ADDED));
    assert!(
        cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![trip_update], ..Default::default() })
            .journeys
            .is_empty()
    );
}

#[test]
fn names_an_added_trip_after_its_properties() {
    let source = realtime_source(|_| {});
    let trip_update = new_trip_update(|trip_update| {
        trip_update.trip_properties = Some(TripProperties {
            trip_id: Some("renfort:12".to_owned()),
            trip_headsign: Some("Renfort".to_owned()),
            ..Default::default()
        })
    });
    let result = cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![trip_update], ..Default::default() });
    assert_eq!(result.journeys[0].destination.as_deref(), Some("Renfort"));
    assert_eq!(result.journeys[0].journey_ref.as_deref(), Some("network:ServiceJourney:renfortx12"));
    assert_eq!(result.journeys[0].service_date.as_deref(), Some("2026-05-18"));
}

#[test]
fn keeps_the_stop_properties_of_the_feed() {
    let source = realtime_source(|_| {});
    let trip_update = new_trip_update(|trip_update| {
        trip_update.stop_time_update[1].stop_time_properties = Some(StopTimeProperties {
            pickup_type: Some(1),
            stop_headsign: Some("Dépôt".to_owned()),
            ..Default::default()
        })
    });
    let result = cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![trip_update], ..Default::default() });
    assert_eq!(result.journeys[0].calls.as_ref().unwrap()[0].flags, ["NO_PICKUP"]);
}

#[test]
fn drops_an_added_trip_reduced_to_a_single_stop() {
    let source = realtime_source(|_| {});
    let trip_update =
        new_trip_update(|trip_update| trip_update.stop_time_update = vec![time_update("A", 1, None, Some("08:00:00"))]);
    assert!(
        cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![trip_update], ..Default::default() })
            .journeys
            .is_empty()
    );
}

#[test]
fn treats_a_deleted_trip_as_canceled() {
    let source = scheduled_source(|_| {});
    let trip_update = TripUpdate {
        timestamp: Some(secs("08:05:00") as u64),
        trip: TripDescriptor { schedule_relationship: Some(schedule_relationship::DELETED), ..descriptor("original") },
        ..Default::default()
    };
    assert!(
        cycle_at(&source, "08:05:00", Realtime { trip_updates: vec![trip_update], ..Default::default() })
            .journeys
            .is_empty()
    );
}

fn canceled(trip_id: &str, time: &str) -> TripUpdate {
    TripUpdate {
        timestamp: Some(secs(time) as u64),
        trip: TripDescriptor { schedule_relationship: Some(schedule_relationship::CANCELED), ..descriptor(trip_id) },
        ..Default::default()
    }
}

#[test]
fn withdraws_a_computed_journey_as_soon_as_the_feed_cancels_it() {
    let source = scheduled_source(|_| {});
    let scheduled = cycle_at(&source, "08:05:00", Realtime::default());
    assert_eq!(scheduled.journeys.len(), 1);
    assert!(scheduled.withdrawn.is_empty());
    let result = cycle_at(
        &source,
        "08:05:30",
        Realtime { trip_updates: vec![canceled("original", "08:05:30")], ..Default::default() },
    );
    assert!(result.journeys.is_empty());
    assert_eq!(result.withdrawn, [scheduled.journeys[0].id.clone()]);
    let again = cycle_at(
        &source,
        "08:06:00",
        Realtime { trip_updates: vec![canceled("original", "08:06:00")], ..Default::default() },
    );
    assert!(again.withdrawn.is_empty());
}

#[test]
fn does_not_withdraw_the_key_taken_over_by_the_next_block_journey() {
    let source = block_source(|options| options.get_ahead_time = Some(Box::new(|_| 300.0)), 120);
    let before = cycle_at(&source, "08:18:00", Realtime::default());
    assert_eq!(journey_refs(&before), ["network:ServiceJourney:t1"]);
    let after = cycle_at(
        &source,
        "08:18:30",
        Realtime { trip_updates: vec![canceled("t1", "08:18:30")], ..Default::default() },
    );
    assert_eq!(after.journeys[0].id, before.journeys[0].id);
    assert_eq!(journey_refs(&after), ["network:ServiceJourney:t2"]);
    assert!(after.withdrawn.is_empty());
}

#[test]
fn rejects_journeys_the_configuration_deems_invalid() {
    let source =
        scheduled_source(|options| options.is_valid_journey = Some(Box::new(|journey| journey.vehicle_ref.is_some())));
    assert!(cycle_at(&source, "08:05:00", Realtime::default()).journeys.is_empty());
}

#[test]
fn guesses_the_trip_of_a_descriptor_without_known_trip_id() {
    let source = realtime_source(|options| options.allow_trip_guessing = true);
    let mut position = vehicle_position("08:05:00", 0.005);
    position.trip = Some(TripDescriptor {
        trip_id: Some("unknown".to_owned()),
        route_id: Some("line:1".to_owned()),
        start_date: Some("20260518".to_owned()),
        start_time: Some("08:00:00".to_owned()),
        ..Default::default()
    });
    let result = cycle_at(&source, "08:05:00", Realtime { vehicle_positions: vec![position], ..Default::default() });
    assert_eq!(result.journeys[0].journey_ref.as_deref(), Some("network:ServiceJourney:original"));
}
