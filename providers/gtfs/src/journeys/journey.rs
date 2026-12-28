use std::collections::HashMap;
use std::sync::Arc;

use serde::Serialize;

use crate::geometry::shape::{Shape, ShapePoint};
use crate::journeys::restore_shape::restore_shape_precision;
use crate::journeys::trip_modification::{TripModificationPlan, build_modified_calls, compute_cancelled_call_ranges};
use crate::realtime::rt::{StopTimeUpdate, TripDescriptor, VehicleDescriptor, stop_relationship};
use crate::static_gtfs::StaticGtfs;
use crate::util::date::Day;
use crate::util::js::js_round;
use crate::util::time::{epoch_ms_from_secs, now_ms, zoned_string};

const VEHICLE_DESCRIPTOR_TTL_MS: i64 = 5 * 60 * 1000;
const DISTANT_JOURNEY_CALLS_RELEASE_MS: i64 = 60 * 60 * 1000;
const POSITION_GUARD_MAX_LAG_MS: f64 = 5.0 * 60.0 * 1000.0;
const POSITION_GUARD_MAX_FREEZE_MS: i64 = 5 * 60 * 1000;
const POSITION_GUARD_TTL_MS: i64 = 3 * 60 * 1000;
const DETOUR_OVERLAP_TOLERANCE_M: f64 = 10.0;
const JOIN_MIN_DISTANCE_M: f64 = 0.5;
const JOIN_MAX_DISTANCE_M: f64 = 2.0 * DETOUR_OVERLAP_TOLERANCE_M;
const DETOUR_TRIM_MIN_DISTANCE_M: f64 = 50.0;
const SHAPE_DIFF_MAX_AWAY_RATIO: f64 = 0.5;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum CallModification {
    Added,
    Removed,
}

pub struct LinePath {
    pub segments: Vec<Vec<(f64, f64)>>,
}

impl LinePath {
    pub fn to_json(&self) -> String {
        crate::util::json::to_json(&serde_json::json!({
            "segments": self.segments.iter().map(|segment| segment.iter().map(|&(lat, lon)| [lat, lon]).collect::<Vec<_>>()).collect::<Vec<_>>()
        }))
    }
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum CallStatus {
    Scheduled,
    Unscheduled,
    Skipped,
}

impl CallStatus {
    pub fn as_str(self) -> &'static str {
        match self {
            CallStatus::Scheduled => "SCHEDULED",
            CallStatus::Unscheduled => "UNSCHEDULED",
            CallStatus::Skipped => "SKIPPED",
        }
    }
}

#[derive(Clone, Debug)]
pub struct Call {
    pub aimed_arrival: i64,
    pub expected_arrival: Option<i64>,
    pub aimed_departure: i64,
    pub expected_departure: Option<i64>,
    pub stop: u32,
    pub assigned_stop: Option<u32>,
    pub sequence: u32,
    pub platform: Option<Arc<str>>,
    pub distance_traveled: Option<f64>,
    pub status: CallStatus,
    pub modification: Option<CallModification>,
    pub flags: u8,
    pub headsign: Option<Arc<str>>,
}

impl Call {
    pub fn arrival_ms(&self) -> i64 {
        self.expected_arrival.unwrap_or(self.aimed_arrival)
    }

    pub fn departure_ms(&self) -> i64 {
        self.expected_departure.unwrap_or(self.aimed_departure)
    }

    pub fn has_dwell(&self) -> bool {
        self.aimed_arrival != self.aimed_departure || self.expected_arrival != self.expected_departure
    }

    fn has_realtime(&self) -> bool {
        if self.modification == Some(CallModification::Added) {
            return false;
        }
        self.expected_arrival.is_some() || self.expected_departure.is_some()
    }

    fn base_status(&self) -> CallStatus {
        match self.modification {
            Some(CallModification::Added) => CallStatus::Unscheduled,
            Some(CallModification::Removed) => CallStatus::Skipped,
            None => CallStatus::Scheduled,
        }
    }
}

#[derive(Serialize, Clone, Copy, PartialEq, Eq, Debug)]
#[serde(rename_all = "UPPERCASE")]
pub enum PositionKind {
    Gps,
    Computed,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct PublishedPosition {
    pub latitude: f64,
    pub longitude: f64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bearing: Option<f64>,
    pub at_stop: bool,
    #[serde(rename = "type")]
    pub kind: PositionKind,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distance_traveled: Option<f64>,
    pub recorded_at: String,
    #[serde(skip)]
    pub recorded_at_ms: i64,
}

pub enum Progress<'a> {
    AtCall(&'a Call),
    Moving { call: &'a Call, distance_traveled: f64, point: ShapePoint },
}

pub fn progress<'a>(calls: &[&'a Call], shape: Option<&Shape>, at_ms: i64) -> Option<Progress<'a>> {
    let first = *calls.first()?;
    let last = *calls.last()?;
    if at_ms <= first.departure_ms() {
        return Some(Progress::AtCall(first));
    }
    if at_ms >= last.arrival_ms() {
        return Some(Progress::AtCall(last));
    }
    let Some(current_index) = calls.iter().rposition(|call| at_ms >= call.arrival_ms()) else {
        return Some(Progress::AtCall(first));
    };
    let current = calls[current_index];
    let departure = current.departure_ms();
    if at_ms <= departure {
        return Some(Progress::AtCall(current));
    }
    let next = calls.get(current_index + 1);
    let (Some(shape), Some(from), Some(to)) =
        (shape, current.distance_traveled, next.and_then(|next| next.distance_traveled))
    else {
        return Some(Progress::AtCall(current));
    };
    let arrival = bounded_arrival_ms(calls, current_index + 1);
    let ratio = ((at_ms - departure) as f64 / (arrival - departure) as f64).min(1.0).max(0.0);
    let distance_traveled = from + (to - from) * ratio;
    Some(match shape.interpolate_at(distance_traveled) {
        Some(point) => Progress::Moving { call: current, distance_traveled, point },
        None => Progress::AtCall(current),
    })
}

pub fn moving_position(
    gtfs: &StaticGtfs,
    call: &Call,
    distance_traveled: f64,
    point: ShapePoint,
    at_ms: i64,
    zone: &str,
) -> PublishedPosition {
    PublishedPosition {
        latitude: point.latitude,
        longitude: point.longitude,
        bearing: Some(point.bearing),
        at_stop: false,
        kind: PositionKind::Computed,
        distance_traveled: Some(distance_traveled),
        recorded_at: zoned_string(at_ms, gtfs.stop(call.stop).time_zone.as_deref().unwrap_or(zone)),
        recorded_at_ms: at_ms,
    }
}

struct PositionGuard {
    distance_traveled: f64,
    position: PublishedPosition,
    updated_at_ms: i64,
    frozen_since_ms: Option<i64>,
}

#[derive(Default)]
struct JourneyState {
    bearing: Option<f64>,
    vehicle_descriptor: Option<VehicleDescriptor>,
    vehicle_descriptor_updated_at: Option<i64>,
    trip_descriptor: Option<TripDescriptor>,
    trip_descriptor_updated_at: Option<i64>,
    has_realtime: bool,
    position_guard: Option<PositionGuard>,
    last_vehicle_position_at_ms: Option<i64>,
    last_trip_update_at_ms: Option<i64>,
    last_published_key: Option<String>,
    created_from_realtime: bool,
    modification_plan: Option<Arc<TripModificationPlan>>,
    modifications_applied: bool,
    detour_shape: Option<Arc<Shape>>,
    cancelled_path: Option<Option<Arc<LinePath>>>,
}

pub struct Journey {
    pub trip: u32,
    pub date: Day,
    pub first_call_arrival_ms: i64,
    pub last_call_departure_ms: i64,
    calls: Option<Vec<Call>>,
    state: Option<Box<JourneyState>>,
}

pub fn compute_calls_for_date(gtfs: &StaticGtfs, trip_idx: u32, date: Day) -> Vec<Call> {
    let store = &gtfs.store;
    let trip = gtfs.trip(trip_idx);
    let tz = gtfs.time_zone_of(trip);
    let start = store.trip_start[trip_idx as usize];
    let count = store.trip_count[trip_idx as usize];
    let pattern_start = store.position_of(start, trip_idx);
    let mut calls = Vec::with_capacity(count as usize);
    for i in 0..count {
        let idx = (start + i) as usize;
        let a_secs = store.arrival_secs[idx];
        let d_secs = store.departure_secs[idx];
        let position = pattern_start + i as usize;
        let stop_idx = store.pattern_stop_idx[position];
        let stop = gtfs.stop(stop_idx);
        let aimed_arrival = epoch_ms_from_secs(date, a_secs, tz);
        let aimed_departure = if d_secs == a_secs { aimed_arrival } else { epoch_ms_from_secs(date, d_secs, tz) };
        let distance = store.pattern_distance[position];
        calls.push(Call {
            aimed_arrival,
            expected_arrival: None,
            aimed_departure,
            expected_departure: None,
            stop: stop_idx,
            assigned_stop: None,
            sequence: store.pattern_sequence[position],
            platform: stop.platform_code.clone(),
            distance_traveled: if distance.is_nan() { None } else { Some(distance as f64) },
            status: CallStatus::Scheduled,
            modification: None,
            flags: store.pattern_flags[position],
            headsign: store.stop_headsign(start + i, trip_idx).cloned(),
        });
    }
    calls
}

fn join_to_shape(points: &[(f64, f64)], detour: &Shape, join_start: bool, join_end: bool) -> Vec<(f64, f64)> {
    let weld = |point: Option<&(f64, f64)>| -> Option<(f64, f64)> {
        let &(latitude, longitude) = point?;
        let projection = detour.project_position(latitude, longitude)?;
        if projection.distance <= JOIN_MIN_DISTANCE_M || projection.distance > JOIN_MAX_DISTANCE_M {
            return None;
        }
        Some((projection.latitude, projection.longitude))
    };
    let mut joined = Vec::with_capacity(points.len() + 2);
    joined.extend(weld(if join_start { points.first() } else { None }));
    joined.extend_from_slice(points);
    joined.extend(weld(if join_end { points.last() } else { None }));
    joined
}

fn split_away_from_shape(
    points: &[(f64, f64)],
    detour: &Shape,
    join_start: bool,
    join_end: bool,
) -> (Vec<Vec<(f64, f64)>>, usize) {
    let distances: Vec<f64> = points.iter().map(|&(lat, lon)| detour.distance_to_position(lat, lon)).collect();
    let mut ranges: Vec<(usize, usize)> = Vec::new();
    let mut away_since: Option<usize> = None;
    let mut away_count = 0;
    let converges = |from: usize, to: usize| distances[from] > JOIN_MIN_DISTANCE_M && distances[to] < distances[from];
    let push_range = |ranges: &mut Vec<(usize, usize)>, first_away: usize, last_away: usize| {
        let floor = ranges.last().map(|range| range.1).unwrap_or(0);
        let mut from = floor.max(first_away.saturating_sub(1));
        if first_away == 0 {
            from = floor.max(0);
        }
        while from > floor && converges(from, from - 1) {
            from -= 1;
        }
        let mut to = (points.len() - 1).min(last_away + 1);
        while to < points.len() - 1 && converges(to, to + 1) {
            to += 1;
        }
        ranges.push((from, to));
    };
    for index in 0..points.len() {
        if distances[index] > DETOUR_OVERLAP_TOLERANCE_M {
            away_since.get_or_insert(index);
            away_count += 1;
            continue;
        }
        if let Some(since) = away_since.take() {
            push_range(&mut ranges, since, index - 1);
        }
    }
    if let Some(since) = away_since {
        push_range(&mut ranges, since, points.len() - 1);
    }
    let segments = ranges
        .into_iter()
        .filter(|(from, to)| to > from)
        .map(|(from, to)| {
            join_to_shape(&points[from..=to], detour, from > 0 || join_start, to < points.len() - 1 || join_end)
        })
        .collect();
    (segments, away_count)
}

pub fn bounded_arrival_ms(calls: &[&Call], index: usize) -> i64 {
    let call = calls[index];
    let mut arrival = call.arrival_ms();
    for later in &calls[index + 1..] {
        let t = later.arrival_ms();
        if t < arrival {
            arrival = t;
        }
    }
    arrival
}

fn estimate_time_at_distance(calls: &[&Call], distance: f64) -> Option<f64> {
    for i in 0..calls.len().saturating_sub(1) {
        let current = calls[i];
        let (Some(from), Some(to)) = (current.distance_traveled, calls[i + 1].distance_traveled) else {
            continue;
        };
        if distance < from || distance > to {
            continue;
        }
        let departure = current.departure_ms() as f64;
        if to <= from {
            return Some(departure);
        }
        let arrival = bounded_arrival_ms(calls, i + 1) as f64;
        return Some(departure + (arrival - departure) * ((distance - from) / (to - from)));
    }
    None
}

fn stop_sequence_offset(calls: &[Call], gtfs: &StaticGtfs, updates: &[StopTimeUpdate]) -> i64 {
    let is_identified = |update: &StopTimeUpdate| update.stop_sequence.is_some() && update.stop_id.is_some();
    let Some(reference) = updates.iter().find(|update| is_identified(update)) else {
        return 0;
    };
    let reference_sequence = reference.stop_sequence.unwrap() as i64;
    let reference_stop = reference.stop_id.as_deref().unwrap();

    for call in calls {
        if call.sequence as i64 == reference_sequence {
            if &*gtfs.stop(call.stop).id == reference_stop {
                return 0;
            }
            break;
        }
    }

    let mut offset: Option<i64> = None;
    for call in calls {
        if &*gtfs.stop(call.stop).id != reference_stop {
            continue;
        }
        let candidate = call.sequence as i64 - reference_sequence;
        if offset.is_none_or(|offset| candidate.abs() < offset.abs()) {
            offset = Some(candidate);
        }
    }
    let Some(offset) = offset else {
        return 0;
    };

    let calls_by_sequence: HashMap<i64, &Call> = calls.iter().map(|call| (call.sequence as i64, call)).collect();
    let consistent = updates.iter().all(|update| {
        !is_identified(update)
            || calls_by_sequence
                .get(&(update.stop_sequence.unwrap() as i64 + offset))
                .is_some_and(|call| Some(&*gtfs.stop(call.stop).id) == update.stop_id.as_deref())
    });
    if consistent { offset } else { 0 }
}

impl Journey {
    pub fn new(trip: u32, date: Day, first_call_arrival_ms: i64, last_call_departure_ms: i64) -> Journey {
        Journey { trip, date, first_call_arrival_ms, last_call_departure_ms, calls: None, state: None }
    }

    pub fn scheduled(gtfs: &StaticGtfs, trip_idx: u32, date: Day, force: bool) -> Option<Journey> {
        let trip = gtfs.trip(trip_idx);
        if !force && !gtfs.service_of(trip).runs_on(date) {
            return None;
        }
        let tz = gtfs.time_zone_of(trip);
        let first = epoch_ms_from_secs(date, gtfs.first_arrival_secs(trip_idx), tz);
        let last = epoch_ms_from_secs(date, gtfs.last_departure_secs(trip_idx), tz);
        Some(Journey::new(trip_idx, date, first, last))
    }

    fn state_mut(&mut self) -> &mut JourneyState {
        self.state.get_or_insert_with(Default::default)
    }

    pub fn calls(&mut self, gtfs: &StaticGtfs) -> &mut Vec<Call> {
        if self.calls.is_none() {
            let scheduled = compute_calls_for_date(gtfs, self.trip, self.date);
            let plan = self.state.as_ref().and_then(|state| state.modification_plan.clone());
            let modified = plan.as_ref().and_then(|plan| build_modified_calls(gtfs, &scheduled, plan));
            if let Some(state) = &mut self.state {
                state.modifications_applied = modified.is_some();
            }
            self.calls = Some(modified.unwrap_or(scheduled));
        }
        self.calls.as_mut().unwrap()
    }

    pub fn calls_snapshot(&self, gtfs: &StaticGtfs) -> std::borrow::Cow<'_, [Call]> {
        if let Some(calls) = &self.calls {
            return std::borrow::Cow::Borrowed(calls);
        }
        let scheduled = compute_calls_for_date(gtfs, self.trip, self.date);
        let plan = self.state.as_ref().and_then(|state| state.modification_plan.as_ref());
        let modified = plan.and_then(|plan| build_modified_calls(gtfs, &scheduled, plan));
        std::borrow::Cow::Owned(modified.unwrap_or(scheduled))
    }

    pub fn has_modifications(&self) -> bool {
        self.state.as_ref().is_some_and(|state| state.modification_plan.is_some())
    }

    pub fn has_stale_sequences(&self, descriptor: Option<&TripDescriptor>) -> bool {
        self.has_modifications() && descriptor.is_none_or(|descriptor| descriptor.modified_trip.is_none())
    }

    pub fn shape(&mut self, gtfs: &StaticGtfs) -> Option<Arc<Shape>> {
        let Some(detour) = self.state.as_ref().and_then(|state| state.modification_plan.as_ref()?.shape.clone()) else {
            return gtfs.shape_of(gtfs.trip(self.trip)).cloned();
        };
        if let Some(trimmed) = self.state.as_ref().and_then(|state| state.detour_shape.clone()) {
            return Some(trimmed);
        }
        let trimmed = self.trim_to_served_calls(gtfs, detour);
        self.state_mut().detour_shape = Some(trimmed.clone());
        Some(trimmed)
    }

    fn trim_to_served_calls(&mut self, gtfs: &StaticGtfs, detour: Arc<Shape>) -> Arc<Shape> {
        self.calls(gtfs);
        if !self.state.as_ref().is_some_and(|state| state.modifications_applied) {
            return detour;
        }
        let calls = self.calls.as_ref().unwrap();
        let first = calls.iter().find(|call| call.modification != Some(CallModification::Removed));
        let last = calls.iter().rev().find(|call| call.modification != Some(CallModification::Removed));
        let (Some(from), Some(to)) =
            (first.and_then(|call| call.distance_traveled), last.and_then(|call| call.distance_traveled))
        else {
            return detour;
        };
        let total = if detour.len() == 0 { 0.0 } else { detour.dist(detour.len() - 1).unwrap_or(0.0) };
        let trim_start = from > DETOUR_TRIM_MIN_DISTANCE_M;
        let trim_end = total - to > DETOUR_TRIM_MIN_DISTANCE_M;
        if !trim_start && !trim_end {
            return detour;
        }
        let from = if trim_start { from } else { 0.0 };
        let to = if trim_end { to } else { total };
        let id = format!(
            "{}@{}-{}",
            detour.id,
            crate::util::js::number_to_string(js_round(from)),
            crate::util::js::number_to_string(js_round(to))
        );
        match detour.slice_between_distances(from, to, Arc::from(id)) {
            Some(sliced) => Arc::new(sliced),
            None => detour,
        }
    }

    pub fn cancelled_path(&mut self, gtfs: &StaticGtfs) -> Option<Arc<LinePath>> {
        self.state.as_ref()?.modification_plan.as_ref()?;
        if let Some(cached) = self.state.as_ref().and_then(|state| state.cancelled_path.clone()) {
            return cached;
        }
        let computed = self.compute_cancelled_path(gtfs).map(Arc::new);
        self.state_mut().cancelled_path = Some(computed.clone());
        computed
    }

    fn compute_cancelled_path(&mut self, gtfs: &StaticGtfs) -> Option<LinePath> {
        let plan = self.state.as_ref()?.modification_plan.clone()?;
        plan.shape.as_ref()?;
        let trip_shape = gtfs.shape_of(gtfs.trip(self.trip))?.clone();
        let detour = self.shape(gtfs)?;
        let scheduled = compute_calls_for_date(gtfs, self.trip, self.date);
        let ranges = compute_cancelled_call_ranges(gtfs, &scheduled, &plan);
        let position = |index: usize| {
            let stop = gtfs.stop(scheduled[index].stop);
            (stop.latitude, stop.longitude)
        };
        let segments: Vec<Vec<(f64, f64)>> = if !ranges.is_empty() {
            ranges
                .iter()
                .flat_map(|range| {
                    let segment =
                        trip_shape.slice_between_positions(position(range.from_index), position(range.to_index));
                    split_away_from_shape(&segment, &detour, range.joins_at_start, range.joins_at_end).0
                })
                .collect()
        } else {
            let points: Vec<(f64, f64)> = trip_shape.points().collect();
            let (segments, away) = split_away_from_shape(&points, &detour, true, true);
            if away as f64 > points.len() as f64 * SHAPE_DIFF_MAX_AWAY_RATIO { Vec::new() } else { segments }
        };
        if segments.is_empty() { None } else { Some(LinePath { segments }) }
    }

    pub fn find_temporary_calls(
        &mut self,
        gtfs: &StaticGtfs,
        area_of: impl Fn(u32) -> Option<u32>,
    ) -> HashMap<usize, bool> {
        let mut temporary = HashMap::new();
        if !self.has_modifications() {
            return temporary;
        }
        let calls = self.calls(gtfs);
        let scheduled_stops: std::collections::HashSet<&str> = calls
            .iter()
            .filter(|call| call.modification != Some(CallModification::Added))
            .map(|call| &*gtfs.stop(call.stop).id)
            .collect();
        let added: Vec<usize> = (0..calls.len())
            .filter(|&index| {
                calls[index].modification == Some(CallModification::Added)
                    && !scheduled_stops.contains(&*gtfs.stop(calls[index].stop).id)
            })
            .collect();
        if added.is_empty() {
            return temporary;
        }
        let skipped_areas: std::collections::HashSet<u32> = calls
            .iter()
            .filter(|call| call.status == CallStatus::Skipped)
            .filter_map(|call| area_of(call.stop))
            .collect();
        for index in added {
            let area = area_of(calls[index].stop);
            temporary.insert(index, area.is_some_and(|area| skipped_areas.contains(&area)));
        }
        temporary
    }

    pub fn apply_modifications(&mut self, gtfs: &StaticGtfs, plan: TripModificationPlan) {
        if self.state.as_ref().and_then(|state| state.modification_plan.as_ref()).map(|current| &current.revision)
            == Some(&plan.revision)
        {
            return;
        }
        let trip_shape = gtfs.shape_of(gtfs.trip(self.trip)).cloned();
        let plan = match (&plan.shape, trip_shape) {
            (Some(shape), Some(trip_shape)) if shape.approximate_coordinates => {
                TripModificationPlan { shape: Some(restore_shape_precision(shape, &trip_shape)), ..plan }
            }
            _ => plan,
        };
        let state = self.state_mut();
        state.modification_plan = Some(Arc::new(plan));
        state.detour_shape = None;
        state.cancelled_path = None;
        self.calls = None;
        self.refresh_bounds(gtfs);
    }

    pub fn clear_modifications(&mut self, gtfs: &StaticGtfs) -> bool {
        let Some(state) = &mut self.state else {
            return false;
        };
        if state.modification_plan.is_none() {
            return false;
        }
        state.modification_plan = None;
        state.modifications_applied = false;
        state.detour_shape = None;
        state.cancelled_path = None;
        state.has_realtime = false;
        self.calls = None;
        self.restore_aimed_bounds(gtfs);
        true
    }

    pub fn materialized_calls(&self) -> Option<&Vec<Call>> {
        self.calls.as_ref()
    }

    pub fn origin_departure_ms(&self, gtfs: &StaticGtfs) -> i64 {
        if let Some(first) = self.calls.as_ref().and_then(|calls| calls.first()) {
            return first.departure_ms();
        }
        let trip = gtfs.trip(self.trip);
        epoch_ms_from_secs(self.date, gtfs.first_departure_secs(self.trip), gtfs.time_zone_of(trip))
    }

    pub fn last_vehicle_position_at_ms(&self) -> Option<i64> {
        self.state.as_ref().and_then(|state| state.last_vehicle_position_at_ms)
    }

    pub fn set_last_vehicle_position_at_ms(&mut self, value: Option<i64>) {
        if value.is_none() && self.state.is_none() {
            return;
        }
        self.state_mut().last_vehicle_position_at_ms = value;
    }

    pub fn last_trip_update_at_ms(&self) -> Option<i64> {
        self.state.as_ref().and_then(|state| state.last_trip_update_at_ms)
    }

    pub fn set_last_trip_update_at_ms(&mut self, value: Option<i64>) {
        if value.is_none() && self.state.is_none() {
            return;
        }
        self.state_mut().last_trip_update_at_ms = value;
    }

    pub fn last_published_key(&self) -> Option<&str> {
        self.state.as_ref().and_then(|state| state.last_published_key.as_deref())
    }

    pub fn set_last_published_key(&mut self, value: String) {
        self.state_mut().last_published_key = Some(value);
    }

    pub fn created_from_realtime(&self) -> bool {
        self.state.as_ref().is_some_and(|state| state.created_from_realtime)
    }

    pub fn set_created_from_realtime(&mut self) {
        self.state_mut().created_from_realtime = true;
    }

    fn set_has_realtime(&mut self, value: bool) {
        if !value && self.state.is_none() {
            return;
        }
        self.state_mut().has_realtime = value;
    }

    pub fn has_realtime(&self) -> bool {
        match &self.calls {
            Some(calls) => calls.iter().any(Call::has_realtime),
            None => self.state.as_ref().is_some_and(|state| state.has_realtime),
        }
    }

    pub fn vehicle_descriptor(&self) -> Option<&VehicleDescriptor> {
        let state = self.state.as_ref()?;
        let updated_at = state.vehicle_descriptor_updated_at?;
        if now_ms() - updated_at > VEHICLE_DESCRIPTOR_TTL_MS {
            return None;
        }
        state.vehicle_descriptor.as_ref()
    }

    pub fn set_vehicle_descriptor(&mut self, descriptor: Option<VehicleDescriptor>, updated_at: i64) {
        let state = self.state_mut();
        state.vehicle_descriptor = descriptor;
        state.vehicle_descriptor_updated_at = Some(updated_at);
    }

    pub fn trip_descriptor(&self) -> Option<&TripDescriptor> {
        let state = self.state.as_ref()?;
        let updated_at = state.trip_descriptor_updated_at?;
        if now_ms() - updated_at > VEHICLE_DESCRIPTOR_TTL_MS {
            return None;
        }
        state.trip_descriptor.as_ref()
    }

    pub fn set_trip_descriptor(&mut self, descriptor: TripDescriptor, updated_at: i64) {
        let state = self.state_mut();
        state.trip_descriptor = Some(descriptor);
        state.trip_descriptor_updated_at = Some(updated_at);
    }

    fn restore_aimed_bounds(&mut self, gtfs: &StaticGtfs) {
        let trip = gtfs.trip(self.trip);
        let tz = gtfs.time_zone_of(trip);
        self.first_call_arrival_ms = epoch_ms_from_secs(self.date, gtfs.first_arrival_secs(self.trip), tz);
        self.last_call_departure_ms = epoch_ms_from_secs(self.date, gtfs.last_departure_secs(self.trip), tz);
    }

    fn refresh_bounds(&mut self, gtfs: &StaticGtfs) {
        let calls = self.calls(gtfs);
        let (Some(first), Some(last)) = (calls.first(), calls.last()) else {
            return;
        };
        let first = first.arrival_ms();
        let last = last.departure_ms();
        self.first_call_arrival_ms = first;
        self.last_call_departure_ms = last;
    }

    pub fn release_unmodified_calls(&mut self, now_ms: i64) {
        let has_realtime_flag = self.state.as_ref().is_some_and(|state| state.has_realtime);
        if now_ms > self.last_call_departure_ms {
            if let Some(state) = &mut self.state {
                state.position_guard = None;
            }
            if !has_realtime_flag {
                self.calls = None;
            }
            return;
        }
        if self.first_call_arrival_ms - now_ms > DISTANT_JOURNEY_CALLS_RELEASE_MS
            && !has_realtime_flag
            && self.last_trip_update_at_ms().is_none()
            && !self.has_modifications()
        {
            self.calls = None;
        }
    }

    pub fn expire_stale_realtime(&mut self, gtfs: &StaticGtfs, now_ms: i64, ttl_ms: i64) -> bool {
        let Some(last) = self.last_trip_update_at_ms() else {
            return false;
        };
        if now_ms - last <= ttl_ms {
            return false;
        }
        self.drop_realtime(gtfs);
        true
    }

    pub fn drop_realtime(&mut self, gtfs: &StaticGtfs) {
        self.set_last_trip_update_at_ms(None);
        self.set_has_realtime(false);
        self.calls = None;
        if self.has_modifications() {
            self.refresh_bounds(gtfs);
            return;
        }
        self.restore_aimed_bounds(gtfs);
    }

    pub fn update_journey(
        &mut self,
        gtfs: &StaticGtfs,
        updates: &[StopTimeUpdate],
        append: bool,
        match_by_stop_id: bool,
    ) {
        let mut by_sequence: HashMap<i64, &StopTimeUpdate> = HashMap::new();
        for update in updates {
            if let Some(sequence) = update.stop_sequence {
                by_sequence.insert(sequence as i64, update);
            }
        }
        let use_stop_id = match_by_stop_id || by_sequence.is_empty();
        let by_stop_id: HashMap<&str, &StopTimeUpdate> = if use_stop_id {
            updates.iter().filter_map(|update| update.stop_id.as_deref().map(|id| (id, update))).collect()
        } else {
            HashMap::new()
        };
        let sequence_offset = if use_stop_id { 0 } else { stop_sequence_offset(self.calls(gtfs), gtfs, updates) };

        let mut arrival_delay: Option<i64> = None;
        let mut departure_delay: Option<i64> = None;

        for call in self.calls(gtfs).iter_mut() {
            if !append {
                call.expected_arrival = None;
                call.expected_departure = None;
                call.assigned_stop = None;
                call.platform = gtfs.stop(call.stop).platform_code.clone();
                call.status = call.base_status();
            }

            if call.modification == Some(CallModification::Removed) {
                continue;
            }

            let mut time_update = if use_stop_id {
                by_stop_id.get(&*gtfs.stop(call.stop).id).copied()
            } else {
                by_sequence.get(&(call.sequence as i64 - sequence_offset)).copied()
            };

            if !use_stop_id
                && let Some(update) = time_update
                && let Some(sequence) = update.stop_sequence
                && sequence as i64 + sequence_offset != call.sequence as i64
            {
                time_update = None;
            }

            if let Some(assigned) = time_update
                .and_then(|update| update.stop_time_properties.as_ref())
                .and_then(|properties| properties.assigned_stop_id.as_deref())
                .filter(|id| !id.is_empty())
                && let Some(&stop) = gtfs.stop_by_id.get(assigned)
            {
                call.assigned_stop = Some(stop);
                call.platform = gtfs.stop(stop).platform_code.clone();
            }

            let relationship = time_update.and_then(|update| update.schedule_relationship);
            if relationship == Some(stop_relationship::NO_DATA) {
                arrival_delay = None;
                departure_delay = None;
                call.status = call.base_status();
                continue;
            }

            if relationship == Some(stop_relationship::SKIPPED) {
                if let Some(delay) = arrival_delay {
                    call.expected_arrival = Some(call.aimed_arrival + delay * 1000);
                }
                if let Some(delay) = departure_delay {
                    call.expected_departure = Some(call.aimed_departure + delay * 1000);
                }
                call.status = CallStatus::Skipped;
                continue;
            }

            let arrival_event = time_update.and_then(|update| update.arrival.as_ref().or(update.departure.as_ref()));
            let departure_event = time_update.and_then(|update| update.departure.as_ref().or(update.arrival.as_ref()));

            if let Some(event) = arrival_event {
                if let Some(time) = event.time {
                    arrival_delay = Some(time - call.aimed_arrival.div_euclid(1000));
                } else if let Some(delay) = event.delay {
                    arrival_delay = Some(delay as i64);
                }
            }
            if let Some(event) = departure_event {
                if let Some(time) = event.time {
                    departure_delay = Some(time - call.aimed_departure.div_euclid(1000));
                } else if let Some(delay) = event.delay {
                    departure_delay = Some(delay as i64);
                }
            }

            if let Some(delay) = arrival_delay {
                call.expected_arrival = Some(call.aimed_arrival + delay * 1000);
            }
            if let Some(delay) = departure_delay {
                call.expected_departure = Some(call.aimed_departure + delay * 1000);
                arrival_delay = Some(delay);
            }
            call.status = call.base_status();
        }

        let has_realtime = self.calls.as_ref().unwrap().iter().any(Call::has_realtime);
        self.set_has_realtime(has_realtime);
        self.refresh_bounds(gtfs);
    }

    pub fn guess_position(&mut self, gtfs: &StaticGtfs, at_ms: i64) -> PublishedPosition {
        let shape = self.shape(gtfs);
        self.calls(gtfs);
        let calls_vec = self.calls.take().unwrap();
        let calls: Vec<&Call> = calls_vec.iter().filter(|call| call.status != CallStatus::Skipped).collect();
        let position = self.compute_position(gtfs, shape.as_deref(), &calls, &calls_vec, at_ms);
        let position = self.apply_position_guard(position, &calls, at_ms);
        self.calls = Some(calls_vec);
        position
    }

    fn compute_position(
        &mut self,
        gtfs: &StaticGtfs,
        shape: Option<&Shape>,
        calls: &[&Call],
        all: &[Call],
        at_ms: i64,
    ) -> PublishedPosition {
        match progress(calls, shape, at_ms).unwrap_or(Progress::AtCall(&all[0])) {
            Progress::AtCall(call) => self.position_at_call(gtfs, shape, call),
            Progress::Moving { call, distance_traveled, point } => {
                self.state_mut().bearing = Some(point.bearing);
                moving_position(gtfs, call, distance_traveled, point, at_ms, gtfs.time_zone_of(gtfs.trip(self.trip)))
            }
        }
    }

    fn position_at_call(&mut self, gtfs: &StaticGtfs, shape: Option<&Shape>, call: &Call) -> PublishedPosition {
        let recorded_at = call.arrival_ms();
        let stop = gtfs.stop(call.stop);
        let point = shape.and_then(|shape| shape.locate_stop(stop.latitude, stop.longitude, call.distance_traveled));
        if let Some(bearing) = point.and_then(|point| point.bearing) {
            self.state_mut().bearing = Some(bearing);
        }
        let trip = gtfs.trip(self.trip);
        let zone = stop.time_zone.as_deref().unwrap_or(gtfs.time_zone_of(trip));
        PublishedPosition {
            latitude: point.map(|point| point.latitude).unwrap_or(stop.latitude),
            longitude: point.map(|point| point.longitude).unwrap_or(stop.longitude),
            bearing: self.state.as_ref().and_then(|state| state.bearing),
            at_stop: true,
            kind: PositionKind::Computed,
            distance_traveled: point.and_then(|point| point.distance_traveled).or(call.distance_traveled),
            recorded_at: zoned_string(recorded_at, zone),
            recorded_at_ms: recorded_at,
        }
    }

    fn apply_position_guard(&mut self, position: PublishedPosition, calls: &[&Call], at_ms: i64) -> PublishedPosition {
        let distance_traveled = match position.distance_traveled {
            Some(distance) if distance.is_finite() => distance,
            _ => {
                if let Some(state) = &mut self.state {
                    state.position_guard = None;
                }
                return position;
            }
        };

        let guard = self.state.as_ref().and_then(|state| state.position_guard.as_ref());
        let reset = match guard {
            None => true,
            Some(guard) => {
                at_ms - guard.updated_at_ms > POSITION_GUARD_TTL_MS || distance_traveled >= guard.distance_traveled
            }
        };
        if reset {
            self.state_mut().position_guard = Some(PositionGuard {
                distance_traveled,
                position: position.clone(),
                updated_at_ms: at_ms,
                frozen_since_ms: None,
            });
            return position;
        }

        let guard = self.state.as_ref().unwrap().position_guard.as_ref().unwrap();
        let catch_up = estimate_time_at_distance(calls, guard.distance_traveled);
        let lag = catch_up.map(|catch_up| catch_up - at_ms as f64).unwrap_or(f64::INFINITY);
        let frozen_since = guard.frozen_since_ms.unwrap_or(at_ms);

        if lag >= POSITION_GUARD_MAX_LAG_MS || at_ms - frozen_since >= POSITION_GUARD_MAX_FREEZE_MS {
            self.state_mut().position_guard = Some(PositionGuard {
                distance_traveled,
                position: position.clone(),
                updated_at_ms: at_ms,
                frozen_since_ms: None,
            });
            return position;
        }

        let state = self.state_mut();
        let guard = state.position_guard.as_mut().unwrap();
        guard.updated_at_ms = at_ms;
        guard.frozen_since_ms = Some(frozen_since);
        let frozen = guard.position.clone();
        state.bearing = frozen.bearing;
        frozen
    }
}
