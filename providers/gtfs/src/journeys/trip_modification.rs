use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use indexmap::IndexMap;

use crate::geometry::shape::Shape;
use crate::journeys::JourneyKey;
use crate::journeys::journey::{Call, CallModification, CallStatus};
use crate::realtime::rt::{StopSelector, TripModifications};
use crate::static_gtfs::StaticGtfs;
use crate::util::date::Day;
use crate::util::time::epoch_ms_from_secs;

const LOOKAHEAD_MS: i64 = 2 * 60 * 60_000;
const ENDED_GRACE_MS: i64 = 60 * 60_000;

#[derive(Clone)]
pub struct ResolvedModification {
    pub start: Option<StopSelector>,
    pub end: Option<StopSelector>,
    pub propagated_delay_ms: i64,
    pub replacement_stops: Vec<(u32, i64)>,
}

#[derive(Clone)]
pub struct TripModificationPlan {
    pub shape: Option<Arc<Shape>>,
    pub modifications: Vec<ResolvedModification>,
    pub revision: String,
}

pub struct CancelledCallRange {
    pub from_index: usize,
    pub to_index: usize,
    pub joins_at_start: bool,
    pub joins_at_end: bool,
}

fn find_stop_index(st: &StaticGtfs, calls: &[Call], selector: Option<&StopSelector>, from: usize) -> Option<usize> {
    let selector = selector?;
    (from..calls.len()).find(|&index| {
        let call = &calls[index];
        match (&selector.stop_sequence, &selector.stop_id) {
            (Some(sequence), _) => call.sequence == *sequence,
            (None, Some(stop_id)) => &*st.stop(call.stop).id == stop_id,
            (None, None) => false,
        }
    })
}

fn order_modifications<'a>(
    st: &StaticGtfs,
    scheduled: &[Call],
    plan: &'a TripModificationPlan,
) -> Option<Vec<&'a ResolvedModification>> {
    if plan.modifications.len() < 2 {
        return Some(plan.modifications.iter().collect());
    }
    let mut ordered = Vec::with_capacity(plan.modifications.len());
    for modification in &plan.modifications {
        let start = find_stop_index(st, scheduled, modification.start.as_ref(), 0)?;
        ordered.push((modification, start));
    }
    ordered.sort_by_key(|(_, start)| *start);
    Some(ordered.into_iter().map(|(modification, _)| modification).collect())
}

pub fn compute_cancelled_call_ranges(
    st: &StaticGtfs,
    scheduled: &[Call],
    plan: &TripModificationPlan,
) -> Vec<CancelledCallRange> {
    let Some(modifications) = order_modifications(st, scheduled, plan) else {
        return Vec::new();
    };
    let mut cursor = 0;
    let mut spans: Vec<(usize, usize)> = Vec::new();
    for modification in modifications {
        let Some(start) = find_stop_index(st, scheduled, modification.start.as_ref(), cursor) else {
            return Vec::new();
        };
        if modification.end.is_none() {
            cursor = if modification.replacement_stops.is_empty() { start + 1 } else { start };
            continue;
        }
        let Some(end) = find_stop_index(st, scheduled, modification.end.as_ref(), start) else {
            return Vec::new();
        };
        cursor = end + 1;
        match spans.last_mut() {
            Some(previous) if previous.1 + 1 == start => previous.1 = end,
            _ => spans.push((start, end)),
        }
    }
    spans
        .into_iter()
        .map(|(start, end)| CancelledCallRange {
            from_index: start.saturating_sub(1),
            to_index: (end + 1).min(scheduled.len() - 1),
            joins_at_start: start > 0,
            joins_at_end: end < scheduled.len() - 1,
        })
        .collect()
}

fn shift(call: &Call, delay_ms: i64) -> Call {
    let mut call = call.clone();
    if delay_ms != 0 {
        call.aimed_arrival += delay_ms;
        call.aimed_departure += delay_ms;
    }
    call
}

pub fn build_modified_calls(st: &StaticGtfs, scheduled: &[Call], plan: &TripModificationPlan) -> Option<Vec<Call>> {
    if scheduled.is_empty() {
        return None;
    }
    let modifications = order_modifications(st, scheduled, plan)?;
    let mut calls: Vec<Call> = Vec::new();
    let mut cursor = 0;
    let mut delay_ms = 0i64;

    for modification in modifications {
        let start = find_stop_index(st, scheduled, modification.start.as_ref(), cursor)?;
        let end = match &modification.end {
            Some(end) => Some(find_stop_index(st, scheduled, Some(end), start)?),
            None => None,
        };
        for call in &scheduled[cursor.min(start)..start] {
            calls.push(shift(call, delay_ms));
        }
        let reference = calls
            .iter()
            .rev()
            .find(|call| call.modification.is_none())
            .cloned()
            .unwrap_or_else(|| shift(&scheduled[start], delay_ms));

        if let Some(end) = end {
            for call in &scheduled[start..=end] {
                let mut removed = shift(call, delay_ms);
                removed.status = CallStatus::Skipped;
                removed.modification = Some(CallModification::Removed);
                calls.push(removed);
            }
            cursor = end + 1;
        } else if modification.replacement_stops.is_empty() {
            calls.push(shift(&scheduled[start], delay_ms));
            cursor = start + 1;
        } else {
            cursor = start;
        }

        for &(stop, travel_ms) in &modification.replacement_stops {
            let time = reference.aimed_departure + travel_ms;
            calls.push(Call {
                aimed_arrival: time,
                expected_arrival: None,
                aimed_departure: time,
                expected_departure: None,
                stop,
                assigned_stop: None,
                sequence: 0,
                platform: st.stop(stop).platform_code.clone(),
                distance_traveled: None,
                status: CallStatus::Unscheduled,
                modification: Some(CallModification::Added),
                flags: 0,
                headsign: None,
            });
        }
        delay_ms += modification.propagated_delay_ms;
    }
    for call in &scheduled[cursor.min(scheduled.len())..] {
        calls.push(shift(call, delay_ms));
    }

    if !calls.iter().any(|call| call.modification != Some(CallModification::Removed)) {
        return None;
    }
    if calls.iter().any(|call| call.modification.is_some()) {
        for (index, call) in calls.iter_mut().enumerate() {
            call.sequence = index as u32 + 1;
        }
    }
    if let Some(shape) = &plan.shape {
        let served: Vec<usize> =
            (0..calls.len()).filter(|&index| calls[index].modification != Some(CallModification::Removed)).collect();
        let positions: Vec<(f64, f64)> = served
            .iter()
            .map(|&index| {
                let stop = st.stop(calls[index].stop);
                (stop.latitude, stop.longitude)
            })
            .collect();
        let distances = shape.project_stops_in_order(&positions);
        for (index, distance) in served.into_iter().zip(distances) {
            calls[index].distance_traveled = Some(distance);
        }
    }
    Some(calls)
}

pub fn index_trip_modifications(
    st: &StaticGtfs,
    entities: &[(String, TripModifications)],
    shapes: &HashMap<String, Arc<Shape>>,
    stops: &indexmap::IndexMap<String, crate::realtime::stop::RealtimeStop>,
    now: i64,
) -> IndexMap<JourneyKey, TripModificationPlan> {
    let mut plans: IndexMap<JourneyKey, TripModificationPlan> = IndexMap::new();
    let mut conflicting: HashSet<JourneyKey> = HashSet::new();

    for (entity_id, entity) in entities {
        let mut dates: IndexMap<Day, ()> = IndexMap::new();
        for service_date in &entity.service_dates {
            if let Some(date) = Day::parse(service_date) {
                dates.insert(date, ());
            }
        }
        if dates.is_empty() {
            continue;
        }
        for selected in &entity.selected_trips {
            if selected.trip_ids.is_empty() {
                continue;
            }
            let shape = selected
                .shape_id
                .as_deref()
                .and_then(|shape_id| shapes.get(shape_id).cloned().or_else(|| st.shape_by_id(shape_id).cloned()));
            if entity.modifications.is_empty() && shape.is_none() {
                continue;
            }
            let resolved: Vec<ResolvedModification> = entity
                .modifications
                .iter()
                .map(|modification| ResolvedModification {
                    start: modification.start_stop_selector.clone(),
                    end: modification.end_stop_selector.clone(),
                    propagated_delay_ms: modification.propagated_modification_delay.unwrap_or(0) as i64 * 1000,
                    replacement_stops: modification
                        .replacement_stops
                        .iter()
                        .filter_map(|replacement| {
                            let stop = st.resolve_stop(replacement.stop_id.as_deref(), stops)?;
                            Some((stop, replacement.travel_time_to_stop.unwrap_or(0) as i64 * 1000))
                        })
                        .collect(),
                })
                .collect();
            let revision =
                format!("{entity_id}|{}|{:?}", selected.shape_id.as_deref().unwrap_or(""), entity.modifications);

            for trip_id in &selected.trip_ids {
                let Some(&trip) = st.trip_by_id.get(trip_id.as_str()) else {
                    continue;
                };
                let zone = st.time_zone_of(st.trip(trip));
                for &date in dates.keys() {
                    if epoch_ms_from_secs(date, st.last_departure_secs(trip), zone) < now - ENDED_GRACE_MS {
                        continue;
                    }
                    if epoch_ms_from_secs(date, st.first_arrival_secs(trip), zone) > now + LOOKAHEAD_MS {
                        continue;
                    }
                    let key = JourneyKey { date, trip };
                    if let Some(existing) = plans.get_mut(&key) {
                        existing.modifications.extend(resolved.iter().cloned());
                        existing.revision = format!("{}&{revision}", existing.revision);
                        if let (Some(shape), Some(current)) = (&shape, &existing.shape) {
                            if shape.id != current.id {
                                conflicting.insert(key);
                            }
                        }
                        if conflicting.contains(&key) {
                            existing.shape = None;
                        } else if existing.shape.is_none() {
                            existing.shape = shape.clone();
                        }
                        continue;
                    }
                    plans.insert(
                        key,
                        TripModificationPlan {
                            shape: shape.clone(),
                            modifications: resolved.clone(),
                            revision: revision.clone(),
                        },
                    );
                }
            }
        }
    }
    plans
}
