use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use indexmap::IndexMap;

use super::added_trip_matching::{Candidate, find_match, scheduled_candidates};
use super::positions::{scatter_overlapping_positions, stack_stopped_positions};
use super::stop_areas::{collect_realtime_stop_areas, realtime_area_key};
use super::vehicle_journey::{PublishedCall, PublishedLine, VehicleJourney, direction_of};
use crate::config::{ExcludeScheduled, JourneyView, Mode};
use crate::download::RealtimeContents;
use crate::model::gtfs::{Route, StaticGtfs, Trip};
use crate::model::journey::{Call, CallStatus, Journey, LinePath, PublishedPosition};
use crate::model::rt::{
    STOPPED_AT, TripDescriptor, TripUpdate, VehicleDescriptor, VehiclePosition, occupancy, stop_relationship,
    wheelchair_override,
};
use crate::model::shape::Shape;
use crate::model::stop_time_store::{DRIVER_PICKUP, NO_DROP_OFF, NO_PICKUP, PHONE_PICKUP, flags_to_strings};
use crate::model::trip_modification::index_trip_modifications;
use crate::source::{BearingTrack, DEFAULT_TRIP_UPDATE_TTL_MS, Gtfs, JourneyKey, Source, SourceState, system_today};
use crate::util::date::Day;
use crate::util::geo::{direction, distance, is_valid_coordinates};
use crate::util::refs;
use crate::util::time::{
    epoch_ms_from_secs, fast_format_iso, format_call_time, guess_start_date, instant_string, offset_ms, parse_gtfs_time,
};

const VEHICLE_POSITION_RETENTION_MS: i64 = 10 * 60 * 1000;
const SHAPE_SNAP_DISTANCE_M: f64 = 20.0;
const MAX_LAYOVER_SECS: i64 = 3600;
const MAX_ADDED_TRIP_STOP_TIME_UPDATES: usize = 250;
const MAX_SHAPE_OFFSET_M: f64 = 50.0;
const MIN_MOVEMENT_M: f64 = 20.0;

pub enum PathValue {
    Shape(Arc<Shape>),
    Cancelled(Arc<LinePath>),
}

pub struct ComputeResult {
    pub journeys: Vec<VehicleJourney>,
    pub paths: Vec<(String, PathValue)>,
    pub withdrawn: Vec<String>,
}

pub fn wheelchair_accessible(trip: Option<&Trip>, descriptors: &[Option<&VehicleDescriptor>]) -> Option<bool> {
    match wheelchair_override(descriptors) {
        Some(value) => value,
        None => trip.and_then(|trip| trip.wheelchair_accessible),
    }
}

fn effective_arrival(call: &Call) -> i64 {
    call.expected_arrival.unwrap_or(call.aimed_arrival)
}

fn effective_departure(call: &Call) -> i64 {
    call.expected_departure.unwrap_or(call.aimed_departure)
}

fn is_outside_window(journey: &Journey, at: i64, ahead_secs: f64, grace: i64) -> bool {
    (at as f64) + ahead_secs * 1000.0 < journey.first_call_arrival_ms as f64
        || at - grace > journey.last_call_departure_ms
}

fn active_calls(journey: &mut Journey, st: &StaticGtfs, at: i64, ahead_secs: f64, grace: i64) -> Option<usize> {
    if is_outside_window(journey, at, ahead_secs, grace) {
        return None;
    }
    let calls = journey.calls(st);
    let first = calls.first()?;
    if (at as f64) + ahead_secs * 1000.0 < effective_arrival(first) as f64 {
        return None;
    }
    let last = calls.last()?;
    if at - grace > effective_departure(last) {
        return None;
    }
    let count = calls.len();
    let call_time = |call: &Call, index: usize| {
        if index == count - 1 { effective_arrival(call) } else { effective_departure(call) }
    };
    let last_passed = calls.iter().enumerate().rposition(|(index, call)| at >= call_time(call, index));
    let first_candidate = last_passed.map(|index| index + 1).unwrap_or(0);
    if first_candidate >= count {
        if at - grace >= effective_arrival(last) {
            return None;
        }
        return Some(count - 1);
    }
    let mut monitored = first_candidate;
    let mut min_time = call_time(&calls[first_candidate], first_candidate);
    for (index, call) in calls.iter().enumerate().skip(first_candidate + 1) {
        let time = call_time(call, index);
        if time < min_time {
            min_time = time;
            monitored = index;
        }
    }
    Some(monitored)
}

fn current_call_headsign(calls: &[Call], at: i64) -> Option<String> {
    let mut headsign = None;
    for call in calls {
        if call.status == CallStatus::Skipped {
            continue;
        }
        if effective_departure(call) > at {
            break;
        }
        if let Some(value) = &call.headsign
            && !value.is_empty()
        {
            headsign = Some(value.to_string());
        }
    }
    headsign
}

fn serialize_call(
    st: &StaticGtfs,
    source: &Source,
    call: &Call,
    is_last: bool,
    network_ref: &str,
    zone: &str,
    temporary: Option<bool>,
) -> PublishedCall {
    let stop = st.stop(call.stop);
    let served = st.stop(call.assigned_stop.unwrap_or(call.stop));
    let aimed = if is_last { call.aimed_arrival } else { call.aimed_departure };
    let expected = if is_last { call.expected_arrival } else { call.expected_departure };
    let dwell =
        !is_last && (call.aimed_arrival != call.aimed_departure || call.expected_arrival != call.expected_departure);
    let stop_zone = stop.time_zone.as_deref();
    PublishedCall {
        aimed_time: format_call_time(aimed, stop_zone, zone),
        expected_time: expected.map(|time| format_call_time(time, stop_zone, zone)),
        aimed_arrival_time: dwell.then(|| format_call_time(call.aimed_arrival, stop_zone, zone)),
        expected_arrival_time: if dwell {
            call.expected_arrival.map(|time| format_call_time(time, stop_zone, zone))
        } else {
            None
        },
        stop_ref: source.stop_ref_of(network_ref, &served.id),
        stop_name: stop.name.to_string(),
        stop_order: call.sequence,
        temporary: temporary.map(|_| true),
        relocated: temporary.filter(|relocated| *relocated),
        distance_traveled: call.distance_traveled,
        latitude: stop.latitude,
        longitude: stop.longitude,
        platform_name: call.platform.as_deref().map(str::to_owned),
        call_status: call.status.as_str(),
        flags: flags_to_strings(call.flags),
    }
}

fn published_line(
    source: &Source,
    network_ref: &str,
    route: Option<&Route>,
    route_id: Option<&str>,
) -> Option<PublishedLine> {
    if let Some(route) = route {
        return Some(PublishedLine {
            reference: source.line_ref_of(network_ref, &route.id),
            number: route.name.to_string(),
            kind: route.route_type.as_str(),
            color: Some(route.color.to_string()),
            text_color: Some(route.text_color.to_string()),
        });
    }
    let route_id = route_id?;
    Some(PublishedLine {
        reference: source.line_ref_of(network_ref, route_id),
        number: route_id.to_owned(),
        kind: "UNKNOWN",
        color: None,
        text_color: None,
    })
}

fn vehicle_ref(
    source: &Source,
    network_ref: &str,
    operator_ref: Option<&str>,
    vehicle: Option<&VehicleDescriptor>,
    journey: Option<&JourneyView>,
) -> Option<String> {
    let number = match &source.options.get_vehicle_ref {
        Some(hook) => hook(vehicle, journey),
        None => vehicle.and_then(|vehicle| vehicle.label.clone().or_else(|| vehicle.id.clone())),
    }?;
    Some(refs::vehicle_ref(network_ref, operator_ref, &number))
}

fn guess_trip(st: &StaticGtfs, descriptor: &TripDescriptor, now: i64) -> Option<u32> {
    let route_id = descriptor.route_id.as_deref()?;
    let start_date = descriptor.start_date.as_deref()?;
    let start_time = descriptor.start_time.as_deref()?;
    let route = st.route_by(route_id)?;
    let start_date = Day::parse(start_date)?;
    let start_secs = parse_gtfs_time(start_time);
    let zone = &st.agencies[route.agency as usize].time_zone;
    if epoch_ms_from_secs(start_date, crate::util::js::to_uint32(start_secs), zone) - now >= 30 * 60 * 1000 {
        return None;
    }
    let direction = descriptor.direction_id.unwrap_or(0);
    st.trips_of_route(route_id).iter().copied().find(|&trip| {
        let record = st.trip(trip);
        record.direction as u32 == direction
            && st.service_of(record).runs_on(start_date)
            && st.stop_time_count(trip) > 0
            && st.first_arrival_secs(trip) as f64 == start_secs
    })
}

fn trip_from_descriptor(st: &StaticGtfs, descriptor: &TripDescriptor, guessing: bool, now: i64) -> Option<u32> {
    if let Some(modified) = &descriptor.modified_trip {
        return st.trip_by_id.get(modified.affected_trip_id.as_deref()?).copied();
    }
    let trip_id = descriptor.trip_id.as_deref()?;
    let Some(&trip) = st.trip_by_id.get(trip_id) else {
        return if guessing { guess_trip(st, descriptor, now) } else { None };
    };
    let record = st.trip(trip);
    if let Some(route_id) = descriptor.route_id.as_deref()
        && &*st.route_of(record).id != route_id
    {
        return None;
    }
    if let Some(direction) = descriptor.direction_id
        && record.direction as u32 != direction
    {
        return None;
    }
    Some(trip)
}

fn start_date_of(st: &StaticGtfs, trip: u32, descriptor: &TripDescriptor, updated_at: i64) -> Option<Day> {
    let declared = descriptor.modified_trip.as_ref().and_then(|modified| modified.start_date.as_deref());
    match declared.or(descriptor.start_date.as_deref()) {
        Some(date) => Day::parse(date),
        None => Some(guess_start_date(st.first_arrival_secs(trip), updated_at, st.time_zone_of(st.trip(trip)))),
    }
}

fn get_or_create_journey(gtfs: &mut Gtfs, trip: u32, date: Day) -> &mut Journey {
    let st = gtfs.st.clone();
    gtfs.journeys.entry(JourneyKey { date, trip }).or_insert_with(|| {
        let mut journey = Journey::scheduled(&st, trip, date, true).unwrap();
        journey.set_created_from_realtime();
        journey
    })
}

fn calls_from_trip_update(
    st: &StaticGtfs,
    trip_update: Option<&TripUpdate>,
    stops: &indexmap::IndexMap<String, crate::model::realtime_stop::RealtimeStop>,
) -> Option<Vec<Call>> {
    let trip_update = trip_update?;
    if trip_update.stop_time_update.len() > MAX_ADDED_TRIP_STOP_TIME_UPDATES {
        return None;
    }
    let mut calls = Vec::new();
    for (index, update) in trip_update.stop_time_update.iter().enumerate() {
        let time = update
            .arrival
            .as_ref()
            .and_then(|event| event.time)
            .or_else(|| update.departure.as_ref().and_then(|event| event.time));
        let Some(arrival_secs) = time else {
            continue;
        };
        let departure_secs = update
            .departure
            .as_ref()
            .and_then(|event| event.time)
            .or_else(|| update.arrival.as_ref().and_then(|event| event.time))
            .unwrap_or(arrival_secs);
        let Some(stop) = st.resolve_stop(update.stop_id.as_deref(), stops) else {
            continue;
        };
        let properties = update.stop_time_properties.as_ref();
        let assigned = st.resolve_stop(properties.and_then(|properties| properties.assigned_stop_id.as_deref()), stops);
        let pickup = properties.and_then(|properties| properties.pickup_type);
        let drop_off = properties.and_then(|properties| properties.drop_off_type);
        let mut flags = 0u8;
        if pickup == Some(1) {
            flags |= NO_PICKUP;
        }
        if drop_off == Some(1) {
            flags |= NO_DROP_OFF;
        }
        if pickup == Some(2) {
            flags |= PHONE_PICKUP;
        }
        if pickup == Some(3) {
            flags |= DRIVER_PICKUP;
        }
        calls.push(Call {
            aimed_arrival: arrival_secs * 1000,
            expected_arrival: Some(arrival_secs * 1000),
            aimed_departure: departure_secs * 1000,
            expected_departure: Some(departure_secs * 1000),
            stop,
            assigned_stop: assigned,
            sequence: update.stop_sequence.unwrap_or(index as u32),
            platform: assigned
                .and_then(|assigned| st.stop(assigned).platform_code.clone())
                .or_else(|| st.stop(stop).platform_code.clone()),
            distance_traveled: None,
            status: if update.schedule_relationship == Some(stop_relationship::SKIPPED) {
                CallStatus::Skipped
            } else {
                CallStatus::Unscheduled
            },
            modification: None,
            flags,
            headsign: properties.and_then(|properties| properties.stop_headsign.as_deref()).map(Arc::from),
        });
    }
    if calls.is_empty() { None } else { Some(calls) }
}

fn advance_bearing_track(previous: Option<BearingTrack>, latitude: f64, longitude: f64) -> BearingTrack {
    let Some(previous) = previous else {
        return BearingTrack { latitude, longitude, bearing: None };
    };
    if distance(previous.latitude, previous.longitude, latitude, longitude) < MIN_MOVEMENT_M {
        return previous;
    }
    BearingTrack {
        latitude,
        longitude,
        bearing: Some(direction(previous.longitude, previous.latitude, longitude, latitude)),
    }
}

struct BlockResolver {
    now: i64,
    cache: HashMap<(Day, Arc<str>), Option<(u32, u32)>>,
}

impl BlockResolver {
    fn previous_trip(&mut self, st: &StaticGtfs, canceled: &HashSet<JourneyKey>, journey: &Journey) -> Option<u32> {
        let block = st.trip(journey.trip).block.clone()?;
        if self.now >= journey.first_call_arrival_ms {
            return None;
        }
        let now = self.now;
        let date = journey.date;
        let layover = *self.cache.entry((date, block.clone())).or_insert_with(|| {
            let mut previous: Option<u32> = None;
            for &trip in st.block_trips.get(&block).map(Vec::as_slice).unwrap_or_default() {
                let record = st.trip(trip);
                if !st.service_of(record).runs_on(date) {
                    continue;
                }
                if epoch_ms_from_secs(date, st.first_arrival_secs(trip), st.time_zone_of(record)) <= now {
                    previous = Some(trip);
                    continue;
                }
                let previous = previous?;
                if canceled.contains(&JourneyKey { date, trip }) {
                    continue;
                }
                if st.first_departure_secs(trip) as i64 - st.last_arrival_secs(previous) as i64 >= MAX_LAYOVER_SECS {
                    return None;
                }
                return Some((previous, trip));
            }
            None
        });
        let (previous, next) = layover?;
        if next == journey.trip { Some(previous) } else { None }
    }
}

struct Pending {
    key: String,
    journey_key: JourneyKey,
    block: Option<Arc<str>>,
    vehicle_journey: VehicleJourney,
}

struct AddedTrip<'a> {
    trip_update: &'a TripUpdate,
    calls: Vec<Call>,
    start_date: Day,
    shape: Option<Arc<Shape>>,
    candidate: Option<(Day, u32)>,
}

fn collect_added_trip<'a>(
    st: &StaticGtfs,
    options: &crate::config::SourceOptions,
    trip_update: &'a TripUpdate,
    rt_shapes: &HashMap<String, Arc<Shape>>,
    rt_stops: &indexmap::IndexMap<String, crate::model::realtime_stop::RealtimeStop>,
    canceled_candidates: &[Candidate],
    added: &mut Vec<AddedTrip<'a>>,
) {
    let Some(mut calls) = calls_from_trip_update(st, Some(trip_update), rt_stops) else {
        return;
    };
    if calls.len() < 2 {
        return;
    }
    let properties = trip_update.trip_properties.as_ref();
    let declared_date =
        properties.and_then(|properties| properties.start_date.as_deref()).or(trip_update.trip.start_date.as_deref());
    let start_date = match declared_date {
        Some(date) => Day::parse(date),
        None => trip_update.trip.route_id.as_deref().and_then(|route_id| st.route_by_id.get(route_id)).map(|&route| {
            crate::util::time::local_day(
                &st.agencies[st.routes[route as usize].agency as usize].time_zone,
                calls[0].aimed_arrival,
            )
        }),
    };
    let Some(start_date) = start_date else {
        return;
    };
    let declared_shape = properties
        .and_then(|properties| properties.shape_id.as_deref())
        .and_then(|shape_id| rt_shapes.get(shape_id).cloned().or_else(|| st.shape_by_id(shape_id).cloned()));
    if let Some(shape) = declared_shape {
        let positions: Vec<(f64, f64)> =
            calls.iter().map(|call| (st.stop(call.stop).latitude, st.stop(call.stop).longitude)).collect();
        for (call, distance) in calls.iter_mut().zip(shape.project_stops_in_order(&positions)) {
            call.distance_traveled = Some(distance);
        }
        added.push(AddedTrip { trip_update, calls, start_date, shape: Some(shape), candidate: None });
        return;
    }
    if options.added_trip_shape_matching {
        let fallback = scheduled_candidates(st, trip_update, &calls, start_date);
        let found = find_match(st, trip_update, &calls, start_date, canceled_candidates)
            .or_else(|| find_match(st, trip_update, &calls, start_date, &fallback));
        if let Some(found) = found {
            let trip = found.candidate.trip;
            added.push(AddedTrip {
                trip_update,
                calls: found.calls,
                start_date,
                shape: st.shape_of(st.trip(trip)).cloned(),
                candidate: Some((found.candidate.date, trip)),
            });
            return;
        }
    }
    if trip_update.trip.schedule_relationship == Some(crate::model::rt::schedule_relationship::NEW)
        || options.added_trip_shape_matching
    {
        added.push(AddedTrip { trip_update, calls, start_date, shape: None, candidate: None });
    }
}

fn added_call_time(calls: &[Call], index: usize) -> i64 {
    if index == calls.len() - 1 { calls[index].aimed_arrival } else { calls[index].aimed_departure }
}

fn active_added_calls(calls: &[Call], at: i64, ahead_secs: f64) -> Option<usize> {
    let first = calls.first()?;
    let last = calls.last()?;
    if (at as f64) + ahead_secs * 1000.0 < first.aimed_arrival as f64 || at > last.aimed_departure {
        return None;
    }
    let last_passed = (0..calls.len()).rposition(|index| at >= added_call_time(calls, index));
    Some(last_passed.map(|index| index + 1).unwrap_or(0).min(calls.len() - 1))
}

fn position_at_added_call(st: &StaticGtfs, call: &Call, shape: &Shape, at: i64, zone: &str) -> PublishedPosition {
    let stop = st.stop(call.stop);
    let point = shape.locate_stop(stop.latitude, stop.longitude, call.distance_traveled);
    PublishedPosition {
        latitude: point.map(|point| point.latitude).unwrap_or(stop.latitude),
        longitude: point.map(|point| point.longitude).unwrap_or(stop.longitude),
        bearing: point.and_then(|point| point.bearing),
        at_stop: true,
        kind: "COMPUTED",
        distance_traveled: point.and_then(|point| point.distance_traveled).or(call.distance_traveled),
        recorded_at: crate::util::time::zoned_string(at, stop.time_zone.as_deref().unwrap_or(zone)),
    }
}

fn guess_added_position(
    st: &StaticGtfs,
    calls: &[Call],
    shape: &Shape,
    at: i64,
    zone: &str,
) -> Option<PublishedPosition> {
    let active: Vec<&Call> =
        calls.iter().filter(|call| call.status != CallStatus::Skipped && call.distance_traveled.is_some()).collect();
    let first = *active.first()?;
    let last = *active.last()?;
    if at <= effective_departure(first) {
        return Some(position_at_added_call(st, first, shape, at, zone));
    }
    if at >= effective_arrival(last) {
        return Some(position_at_added_call(st, last, shape, at, zone));
    }
    let Some(current_index) = active.iter().rposition(|call| at >= effective_arrival(call)) else {
        return Some(position_at_added_call(st, first, shape, at, zone));
    };
    let current = active[current_index];
    let departure = effective_departure(current);
    if at <= departure {
        return Some(position_at_added_call(st, current, shape, at, zone));
    }
    let (Some(from), Some(to)) =
        (current.distance_traveled, active.get(current_index + 1).and_then(|next| next.distance_traveled))
    else {
        return Some(position_at_added_call(st, current, shape, at, zone));
    };
    let arrival = crate::model::journey::bounded_arrival_ms(&active, current_index + 1);
    let ratio = ((at - departure) as f64 / (arrival - departure) as f64).min(1.0).max(0.0);
    let distance_traveled = from + (to - from) * ratio;
    let Some(point) = shape.interpolate_at(distance_traveled) else {
        return Some(position_at_added_call(st, current, shape, at, zone));
    };
    let stop = st.stop(current.stop);
    Some(PublishedPosition {
        latitude: point.latitude,
        longitude: point.longitude,
        bearing: Some(point.bearing),
        at_stop: false,
        kind: "COMPUTED",
        distance_traveled: Some(distance_traveled),
        recorded_at: crate::util::time::zoned_string(at, stop.time_zone.as_deref().unwrap_or(zone)),
    })
}

fn position_from_last_passed_added_call(
    st: &StaticGtfs,
    calls: &[Call],
    at: i64,
    zone: &str,
) -> Option<PublishedPosition> {
    let last_passed = (0..calls.len()).rposition(|index| at >= added_call_time(calls, index));
    let call = calls.get(last_passed.unwrap_or(0))?;
    let stop = st.stop(call.stop);
    Some(PublishedPosition {
        latitude: stop.latitude,
        longitude: stop.longitude,
        bearing: None,
        at_stop: true,
        kind: "COMPUTED",
        distance_traveled: None,
        recorded_at: crate::util::time::zoned_string(at, stop.time_zone.as_deref().unwrap_or(zone)),
    })
}

fn calls_from_vehicle_position(
    journey: &mut Journey,
    st: &StaticGtfs,
    vehicle_position: &VehiclePosition,
    now: i64,
) -> Option<usize> {
    let use_stop_id = journey.has_stale_sequences(vehicle_position.trip.as_ref());
    let calls = journey.calls(st);
    let index = match (vehicle_position.current_stop_sequence, vehicle_position.stop_id.as_deref()) {
        (Some(sequence), _) if !use_stop_id => calls.iter().position(|call| call.sequence >= sequence),
        (_, Some(stop_id)) => calls.iter().position(|call| {
            &*st.stop(call.stop).id == stop_id
                || call.assigned_stop.is_some_and(|assigned| &*st.stop(assigned).id == stop_id)
        }),
        _ => None,
    };
    match index {
        Some(index) => Some(index),
        None => active_calls(journey, st, now, f64::INFINITY, 0),
    }
}

fn hook_value(
    hook: &Option<Box<dyn Fn(Option<&JourneyView>, Option<&VehicleDescriptor>) -> Option<String> + Send + Sync>>,
    view: Option<&JourneyView>,
    vehicle: Option<&VehicleDescriptor>,
) -> Option<String> {
    hook.as_ref().and_then(|hook| hook(view, vehicle))
}

pub fn compute(
    source: &Source,
    state: &mut SourceState,
    contents: RealtimeContents,
    now: i64,
    download_ms: u128,
) -> ComputeResult {
    let started = std::time::Instant::now();
    let last_compute_at_ms = state.last_compute_at_ms;
    for (href, types) in &contents.observed {
        state.observed_entity_types.entry(href.clone()).or_default().extend(types.iter().copied());
    }
    let failed_feed_count = contents.failed_feed_count;
    let alerts = contents.alerts();
    if failed_feed_count == 0 || !alerts.is_empty() {
        state.service_alerts = alerts;
    }
    let Some(gtfs) = state.gtfs.as_mut() else {
        return ComputeResult { journeys: Vec::new(), paths: Vec::new(), withdrawn: Vec::new() };
    };
    let st = gtfs.st.clone();
    let options = &source.options;
    let rt_shapes = contents.shapes();
    let rt_stops = contents.stops();

    let mut non_commercial: HashMap<String, &TripUpdate> = HashMap::new();
    let trip_updates: Vec<&TripUpdate> = match &options.is_non_commercial_trip_update {
        None => contents.trip_updates().collect(),
        Some(is_non_commercial) => contents
            .trip_updates()
            .filter(|trip_update| {
                if !is_non_commercial(trip_update) {
                    return true;
                }
                if let Some(id) = trip_update.vehicle.as_ref().and_then(|vehicle| vehicle.id.clone()) {
                    non_commercial.insert(id, trip_update);
                }
                false
            })
            .collect(),
    };

    let mut active: IndexMap<String, VehicleJourney> = IndexMap::new();
    let mut paths: IndexMap<String, PathValue> = IndexMap::new();
    let mut position_shapes: HashMap<String, Arc<Shape>> = HashMap::new();
    let mut handled_journeys: HashSet<JourneyKey> = HashSet::new();
    let mut handled_blocks: HashSet<Arc<str>> = HashSet::new();
    let mut canceled: HashSet<JourneyKey> = HashSet::new();
    let mut computed_publications: HashMap<String, JourneyKey> = HashMap::new();
    let mut bearing_tracks: HashMap<String, BearingTrack> = HashMap::new();
    let mut added_trips: Vec<AddedTrip> = Vec::new();
    let ttl = options.trip_update_ttl_ms.unwrap_or(DEFAULT_TRIP_UPDATE_TTL_MS);

    let path_ref = |paths: &mut IndexMap<String, PathValue>, network_ref: &str, shape: Option<&Arc<Shape>>| {
        let shape = shape?;
        if options.disable_route_paths {
            return None;
        }
        let reference = refs::route_path_ref(network_ref, source.id, &shape.id);
        paths.entry(reference.clone()).or_insert_with(|| PathValue::Shape(shape.clone()));
        Some(reference)
    };
    let cancelled_path_ref = |paths: &mut IndexMap<String, PathValue>, network_ref: &str, journey: &mut Journey| {
        if options.disable_route_paths {
            return None;
        }
        let cancelled = journey.cancelled_path(&st)?;
        let reference =
            refs::cancelled_path_ref(network_ref, source.id, &st.trip(journey.trip).id, &journey.date.to_string());
        paths.insert(reference.clone(), PathValue::Cancelled(cancelled));
        Some(reference)
    };
    let accepts = |vehicle_journey: &mut VehicleJourney| {
        options.is_valid_journey.as_ref().is_none_or(|is_valid| is_valid(vehicle_journey))
    };

    let trip_modifications = contents.trip_modifications();
    let mut seen_modified: HashSet<JourneyKey> = HashSet::new();
    if !trip_modifications.is_empty() {
        for (key, plan) in index_trip_modifications(&st, &trip_modifications, &rt_shapes, &rt_stops, now) {
            let journey =
                gtfs.journeys.entry(key).or_insert_with(|| Journey::scheduled(&st, key.trip, key.date, true).unwrap());
            journey.apply_modifications(&st, plan);
            state.modified_journey_keys.insert(key);
            seen_modified.insert(key);
        }
    }
    if failed_feed_count == 0 {
        let lifted: Vec<JourneyKey> =
            state.modified_journey_keys.iter().filter(|key| !seen_modified.contains(key)).copied().collect();
        for key in lifted {
            if let Some(journey) = gtfs.journeys.get_mut(&key) {
                journey.clear_modifications(&st);
            }
            state.modified_journey_keys.shift_remove(&key);
        }
    }

    let realtime_areas = collect_realtime_stop_areas(&st, &mut gtfs.journeys, &state.modified_journey_keys);
    state.realtime_stop_areas = realtime_areas.clone();
    let area_of = |stop: u32| realtime_area_key(&st, &realtime_areas, stop);

    let mut oversized = 0usize;
    let mut canceled_candidates: Vec<Candidate> = Vec::new();
    for &trip_update in &trip_updates {
        let updated_at = trip_update.timestamp.unwrap_or(0) as i64 * 1000;
        let Some(trip) = trip_from_descriptor(&st, &trip_update.trip, options.allow_trip_guessing, now) else {
            continue;
        };
        if trip_update.trip.is_canceled()
            && let Some(date) = start_date_of(&st, trip, &trip_update.trip, updated_at)
        {
            canceled.insert(JourneyKey { date, trip });
            if options.added_trip_shape_matching && st.trip(trip).shape.is_some() {
                canceled_candidates.push(Candidate {
                    date,
                    trip,
                    calls: crate::model::journey::compute_calls_for_date(&st, trip, date),
                });
            }
        }
    }
    for &trip_update in &trip_updates {
        let updated_at = trip_update.timestamp.unwrap_or(0) as i64 * 1000;
        let Some(trip) = trip_from_descriptor(&st, &trip_update.trip, options.allow_trip_guessing, now) else {
            if trip_update.trip.is_added() {
                if trip_update.stop_time_update.len() > MAX_ADDED_TRIP_STOP_TIME_UPDATES {
                    oversized += 1;
                    continue;
                }
                collect_added_trip(
                    &st,
                    options,
                    trip_update,
                    &rt_shapes,
                    &rt_stops,
                    &canceled_candidates,
                    &mut added_trips,
                );
            }
            continue;
        };
        if trip_update.trip.is_canceled() || st.stop_time_count(trip) < 2 {
            continue;
        }
        let Some(date) = start_date_of(&st, trip, &trip_update.trip, updated_at) else {
            continue;
        };
        if canceled.contains(&JourneyKey { date, trip }) {
            continue;
        }
        let journey = get_or_create_journey(gtfs, trip, date);
        let by_stop_id = journey.has_stale_sequences(Some(&trip_update.trip));
        journey.update_journey(&st, &trip_update.stop_time_update, options.append_trip_update_information, by_stop_id);
        journey.set_vehicle_descriptor(trip_update.vehicle.clone(), updated_at);
        journey.set_trip_descriptor(trip_update.trip.clone(), updated_at);
        journey.set_last_trip_update_at_ms(Some(now));
    }
    if oversized > 0 {
        source.log.warn(
            &format!(
                "Ignored {oversized} added trips with more than {MAX_ADDED_TRIP_STOP_TIME_UPDATES} stop time updates"
            ),
            None,
        );
    }

    state.canceled_journey_keys = if failed_feed_count == 0 {
        canceled.clone()
    } else {
        state.canceled_journey_keys.union(&canceled).copied().collect()
    };

    if failed_feed_count == 0 {
        for journey in gtfs.journeys.values_mut() {
            journey.expire_stale_realtime(&st, now, ttl);
        }
    }

    let mut active_trip_updates: HashMap<&str, &TripUpdate> = HashMap::new();
    for &trip_update in &trip_updates {
        let Some(trip_id) = trip_update.trip.trip_id.as_deref() else {
            continue;
        };
        if trip_update.trip.is_canceled() || active_trip_updates.contains_key(trip_id) {
            continue;
        }
        active_trip_updates.insert(trip_id, trip_update);
    }

    let today = system_today();
    for downloaded_position in contents.vehicle_positions() {
        let non_commercial_trip_update = downloaded_position
            .vehicle
            .as_ref()
            .and_then(|vehicle| vehicle.id.as_deref())
            .and_then(|id| non_commercial.get(id).copied());
        let detached;
        let vehicle_position = if non_commercial_trip_update.is_some() {
            detached = VehiclePosition { trip: None, ..downloaded_position.clone() };
            &detached
        } else {
            downloaded_position
        };
        let Some(position) = &vehicle_position.position else {
            continue;
        };
        let (latitude, longitude) = (position.latitude as f64, position.longitude as f64);
        if !is_valid_coordinates(latitude, longitude) {
            continue;
        }
        let Some(vehicle) = vehicle_position.vehicle.as_ref() else {
            continue;
        };
        let timestamp = vehicle_position.timestamp.unwrap_or(0) as i64;
        let is_stale = options
            .max_vehicle_position_age_ms
            .is_some_and(|max_age| timestamp > 0 && now - timestamp * 1000 >= max_age);
        let updated_at = timestamp * 1000;

        let mut journey_key: Option<JourneyKey> = None;
        if let Some(descriptor) = &vehicle_position.trip
            && let Some(trip) = trip_from_descriptor(&st, descriptor, options.allow_trip_guessing, now)
        {
            let date = match descriptor.start_date.as_deref() {
                Some(date) => Day::parse(date).unwrap_or(today),
                None if st.stop_time_count(trip) > 0 => {
                    guess_start_date(st.first_arrival_secs(trip), updated_at, st.time_zone_of(st.trip(trip)))
                }
                None => today,
            };
            let key = JourneyKey { date, trip };
            if canceled.contains(&key) {
                continue;
            }
            if is_stale {
                if let Some(journey) = gtfs.journeys.get_mut(&key) {
                    journey.drop_realtime(&st);
                }
                continue;
            }
            let journey = get_or_create_journey(gtfs, trip, date);
            if (now - updated_at) as f64 / 60000.0 >= 10.0 {
                let last = journey.calls(&st).last().unwrap();
                if now > effective_departure(last) {
                    continue;
                }
            }
            handled_journeys.insert(key);
            journey.set_last_vehicle_position_at_ms(Some(now));
            if let Some(block) = &st.trip(trip).block {
                handled_blocks.insert(block.clone());
            }
            journey_key = Some(key);
        }

        if journey_key.is_none() && (is_stale || (now - updated_at) as f64 / 60000.0 >= 5.0) {
            continue;
        }

        let mut journey = journey_key.map(|key| gtfs.journeys.get_mut(&key).unwrap());
        let view = journey.as_deref().map(|journey| JourneyView { gtfs: &st, journey });
        let Some(network_ref) = source.network_ref(view.as_ref(), Some(vehicle), vehicle_position.trip.as_ref()) else {
            continue;
        };
        let operator_ref = source.operator_ref(view.as_ref(), Some(vehicle));
        let mission_code = hook_value(&options.get_mission_code, view.as_ref(), Some(vehicle));
        let voiture_number = hook_value(&options.get_voiture_number, view.as_ref(), Some(vehicle));
        let destination_hook = hook_value(&options.get_destination, view.as_ref(), Some(vehicle));
        let published_vehicle_ref =
            vehicle_ref(source, &network_ref, operator_ref.as_deref(), Some(vehicle), view.as_ref());

        let unknown_trip_update = if journey.is_none() {
            vehicle_position
                .trip
                .as_ref()
                .and_then(|trip| trip.trip_id.as_deref())
                .and_then(|trip_id| active_trip_updates.get(trip_id).copied())
        } else {
            None
        };
        let unknown_trip_calls = calls_from_trip_update(&st, unknown_trip_update, &rt_stops);

        let key = refs::vehicle_tracking_id(
            &network_ref,
            operator_ref.as_deref(),
            vehicle.id.as_deref().unwrap_or("undefined"),
        );
        let trip_record = journey.as_ref().map(|journey| st.trip(journey.trip));
        let zone = trip_record.map(|trip| st.time_zone_of(trip)).unwrap_or("Europe/Paris").to_owned();
        let offset = offset_ms(&zone, now);

        let mut published_calls: Option<Vec<PublishedCall>> = None;
        let mut shape: Option<Arc<Shape>> = None;
        let mut destination = destination_hook;
        let mut cancelled_ref = None;
        let mut journey_descriptor = None;
        let mut service_date = None;
        if let Some(journey) = journey.as_deref_mut() {
            let start = calls_from_vehicle_position(journey, &st, vehicle_position, now);
            let temporary = journey.find_temporary_calls(&st, area_of);
            let calls = journey.calls(&st);
            let start = start.unwrap_or(calls.len());
            let count = calls.len() - start;
            published_calls = Some(
                calls[start..]
                    .iter()
                    .enumerate()
                    .map(|(offset, call)| {
                        serialize_call(
                            &st,
                            source,
                            call,
                            offset == count - 1,
                            &network_ref,
                            &zone,
                            temporary.get(&(start + offset)).copied(),
                        )
                    })
                    .collect(),
            );
            destination = destination.or_else(|| current_call_headsign(journey.calls(&st), now));
            shape = journey.shape(&st);
            cancelled_ref = cancelled_path_ref(&mut paths, &network_ref, journey);
            journey_descriptor = journey.vehicle_descriptor().cloned();
            service_date = Some(journey.date.to_string());
        } else if let Some(unknown) = &unknown_trip_calls {
            let calls: Vec<&Call> = unknown.iter().filter(|call| now < call.aimed_departure).collect();
            let count = calls.len();
            published_calls = Some(
                calls
                    .iter()
                    .enumerate()
                    .map(|(index, call)| {
                        serialize_call(&st, source, call, index == count - 1, &network_ref, &zone, None)
                    })
                    .collect(),
            );
        }

        let projection = if options.snap_vehicle_positions_to_shape {
            shape.as_ref().and_then(|shape| shape.project_position(latitude, longitude))
        } else {
            None
        };
        let snapped = projection.filter(|projection| projection.distance <= SHAPE_SNAP_DISTANCE_M);
        let reported_bearing = position.bearing.map(|bearing| bearing as f64);
        let mut bearing = snapped.and_then(|snapped| snapped.bearing).or(reported_bearing);
        if reported_bearing.is_none() {
            let track = advance_bearing_track(state.bearing_tracks.get(&key).copied(), latitude, longitude);
            bearing_tracks.insert(key.clone(), track);
            if bearing.is_none() {
                let from_shape = shape
                    .as_ref()
                    .and_then(|shape| shape.project_position(latitude, longitude))
                    .filter(|projection| projection.bearing.is_some() && projection.distance <= MAX_SHAPE_OFFSET_M)
                    .and_then(|projection| projection.bearing);
                bearing = from_shape.or(track.bearing);
            }
        }

        let destination = destination
            .or_else(|| trip_record.and_then(|trip| trip.headsign.as_deref().map(str::to_owned)))
            .or_else(|| {
                unknown_trip_update
                    .and_then(|update| update.trip_properties.as_ref())
                    .and_then(|properties| properties.trip_headsign.clone())
            })
            .or_else(|| {
                non_commercial_trip_update
                    .and_then(|update| update.trip_properties.as_ref())
                    .and_then(|properties| properties.trip_headsign.clone())
            })
            .or_else(|| unknown_trip_calls.as_ref().and_then(|calls| current_call_headsign(calls, now)))
            .or_else(|| {
                unknown_trip_calls
                    .as_ref()
                    .and_then(|calls| calls.iter().rfind(|call| call.status != CallStatus::Skipped))
                    .map(|call| st.stop(call.stop).name.to_string())
            });

        let mut vehicle_journey = VehicleJourney {
            id: key.clone(),
            line: published_line(
                source,
                &network_ref,
                trip_record.map(|trip| st.route_of(trip)),
                vehicle_position.trip.as_ref().and_then(|trip| trip.route_id.as_deref()),
            ),
            direction: direction_of(
                trip_record
                    .map(|trip| trip.direction as u32)
                    .or_else(|| vehicle_position.trip.as_ref().and_then(|trip| trip.direction_id)),
            ),
            calls: published_calls,
            destination,
            mission_code,
            voiture_number,
            wheelchair_accessible: wheelchair_accessible(trip_record, &[Some(vehicle), journey_descriptor.as_ref()]),
            bikes_allowed: trip_record.and_then(|trip| trip.bikes_allowed),
            position: PublishedPosition {
                latitude: snapped.map(|snapped| snapped.latitude).unwrap_or(latitude),
                longitude: snapped.map(|snapped| snapped.longitude).unwrap_or(longitude),
                bearing,
                at_stop: vehicle_position.current_status == Some(STOPPED_AT),
                kind: "GPS",
                distance_traveled: None,
                recorded_at: fast_format_iso(timestamp * 1000, offset),
            },
            path_ref: path_ref(&mut paths, &network_ref, shape.as_ref()),
            cancelled_path_ref: cancelled_ref,
            is_added: if journey.is_none() { Some(true) } else { None },
            occupancy: occupancy(vehicle_position.occupancy_status),
            journey_ref: trip_record.map(|trip| source.journey_ref_of(&network_ref, &trip.id)),
            network_ref: network_ref.clone(),
            operator_ref,
            vehicle_ref: published_vehicle_ref,
            has_real_vehicle: None,
            service_date,
            updated_at: instant_string(updated_at),
        };
        if accepts(&mut vehicle_journey) {
            active.insert(key, vehicle_journey);
        }
    }

    gtfs.journeys.retain(|key, journey| {
        !journey.created_from_realtime()
            || handled_journeys.contains(key)
            || journey.last_trip_update_at_ms().is_some()
            || journey.has_modifications()
    });

    if options.mode != Mode::VpOnly && options.mode != Mode::NoTu {
        let mut ordered: Vec<&AddedTrip> = added_trips.iter().collect();
        ordered.sort_by_key(|added| added.calls.last().is_some_and(|last| now >= last.aimed_arrival));
        for added in ordered {
            let trip_update = added.trip_update;
            let vehicle = trip_update.vehicle.as_ref();
            let candidate_journey = added.candidate.and_then(|(date, trip)| Journey::scheduled(&st, trip, date, true));
            let candidate_view = candidate_journey.as_ref().map(|journey| JourneyView { gtfs: &st, journey });
            let candidate_trip = added.candidate.map(|(_, trip)| st.trip(trip));
            let route = candidate_trip.map(|trip| st.route_of(trip)).or_else(|| {
                trip_update
                    .trip
                    .route_id
                    .as_deref()
                    .and_then(|route_id| st.route_by_id.get(route_id))
                    .map(|&route| &st.routes[route as usize])
            });
            let Some(network_ref) = source.network_ref(candidate_view.as_ref(), vehicle, Some(&trip_update.trip))
            else {
                continue;
            };
            let operator_ref = source.operator_ref(candidate_view.as_ref(), vehicle);
            let raw_trip_ref = trip_update
                .trip_properties
                .as_ref()
                .and_then(|properties| properties.trip_id.as_deref())
                .or(trip_update.trip.trip_id.as_deref());
            let trip_ref = raw_trip_ref.map(|trip_ref| source.trip_ref_of(trip_ref));
            let service_date = added.start_date.to_string();
            let key = match vehicle {
                Some(vehicle) => refs::vehicle_tracking_id(
                    &network_ref,
                    operator_ref.as_deref(),
                    vehicle.id.as_deref().unwrap_or("undefined"),
                ),
                None => refs::service_journey_id(
                    &network_ref,
                    operator_ref.as_deref(),
                    trip_ref.as_deref().unwrap_or(&service_date),
                    &service_date,
                ),
            };
            if active.contains_key(&key) {
                continue;
            }
            let ahead = options.get_ahead_time.as_ref().map(|hook| hook(candidate_view.as_ref())).unwrap_or(0.0);
            let Some(start) = active_added_calls(&added.calls, now, ahead) else {
                continue;
            };
            let zone = route
                .map(|route| st.agencies[route.agency as usize].time_zone.to_string())
                .unwrap_or_else(|| "Europe/Paris".to_owned());
            let position = match &added.shape {
                Some(shape) => guess_added_position(&st, &added.calls, shape, now, &zone),
                None => position_from_last_passed_added_call(&st, &added.calls, now, &zone),
            };
            let Some(position) = position else {
                continue;
            };
            let calls = &added.calls[start..];
            let count = calls.len();
            let mut vehicle_journey = VehicleJourney {
                id: key.clone(),
                line: published_line(source, &network_ref, route, trip_update.trip.route_id.as_deref()),
                direction: direction_of(
                    trip_update.trip.direction_id.or(candidate_trip.map(|trip| trip.direction as u32)),
                ),
                calls: Some(
                    calls
                        .iter()
                        .enumerate()
                        .map(|(index, call)| {
                            serialize_call(&st, source, call, index == count - 1, &network_ref, &zone, None)
                        })
                        .collect(),
                ),
                destination: hook_value(&options.get_destination, candidate_view.as_ref(), vehicle)
                    .or_else(|| {
                        trip_update.trip_properties.as_ref().and_then(|properties| properties.trip_headsign.clone())
                    })
                    .or_else(|| current_call_headsign(&added.calls, now))
                    .or_else(|| candidate_view.as_ref().and_then(|view| current_call_headsign(&view.calls(), now)))
                    .or_else(|| candidate_trip.and_then(|trip| trip.headsign.as_deref().map(str::to_owned))),
                mission_code: hook_value(&options.get_mission_code, candidate_view.as_ref(), vehicle),
                voiture_number: hook_value(&options.get_voiture_number, candidate_view.as_ref(), vehicle),
                wheelchair_accessible: wheelchair_accessible(None, &[vehicle]),
                bikes_allowed: None,
                position,
                path_ref: path_ref(&mut paths, &network_ref, added.shape.as_ref()),
                cancelled_path_ref: None,
                is_added: Some(true),
                occupancy: None,
                journey_ref: trip_ref.as_deref().map(|trip_ref| refs::service_journey_ref(&network_ref, trip_ref)),
                network_ref: network_ref.clone(),
                operator_ref: operator_ref.clone(),
                vehicle_ref: vehicle_ref(
                    source,
                    &network_ref,
                    operator_ref.as_deref(),
                    vehicle,
                    candidate_view.as_ref(),
                ),
                has_real_vehicle: None,
                service_date: Some(service_date),
                updated_at: instant_string(trip_update.timestamp.unwrap_or(0) as i64 * 1000),
            };
            if let Some(shape) = &added.shape {
                position_shapes.insert(key.clone(), shape.clone());
            }
            if accepts(&mut vehicle_journey) {
                active.insert(key, vehicle_journey);
            }
        }
    }

    if options.mode != Mode::VpOnly {
        let now_string = instant_string(now);
        let grace = match last_compute_at_ms {
            None => 0,
            Some(last) => (now - last).max(0).min(crate::source::MAX_TERMINUS_GRACE_MS),
        };
        let mut ended: Vec<Pending> = Vec::new();
        let mut awaiting: Vec<(Pending, Arc<str>)> = Vec::new();
        let mut resolver = BlockResolver { now, cache: HashMap::new() };

        let keys: Vec<JourneyKey> = gtfs.journeys.keys().copied().collect();
        for journey_key in keys {
            if handled_journeys.contains(&journey_key) || canceled.contains(&journey_key) {
                continue;
            }
            let trip = st.trip(journey_key.trip);
            if trip.block.as_ref().is_some_and(|block| handled_blocks.contains(block)) {
                continue;
            }
            let ahead = {
                let journey = &gtfs.journeys[&journey_key];
                options
                    .get_ahead_time
                    .as_ref()
                    .map(|hook| hook(Some(&JourneyView { gtfs: &st, journey })))
                    .unwrap_or(0.0)
            };
            let mut awaits_departure = false;
            if is_outside_window(&gtfs.journeys[&journey_key], now, ahead, grace) {
                let Some(previous) = resolver.previous_trip(&st, &canceled, &gtfs.journeys[&journey_key]) else {
                    continue;
                };
                let last_seen = gtfs
                    .journeys
                    .get(&JourneyKey { date: journey_key.date, trip: previous })
                    .and_then(|journey| journey.last_vehicle_position_at_ms());
                if last_seen.is_some_and(|last_seen| now - last_seen < VEHICLE_POSITION_RETENTION_MS) {
                    continue;
                }
                awaits_departure = true;
            }

            let journey = gtfs.journeys.get_mut(&journey_key).unwrap();
            let descriptor = journey.vehicle_descriptor().cloned();
            let trip_descriptor = journey.trip_descriptor().cloned();
            let (network_ref, operator_ref, mission_code, voiture_number, destination_hook, published_vehicle_ref) = {
                let view = JourneyView { gtfs: &st, journey };
                let Some(network_ref) = source.network_ref(Some(&view), descriptor.as_ref(), trip_descriptor.as_ref())
                else {
                    continue;
                };
                let operator_ref = source.operator_ref(Some(&view), descriptor.as_ref());
                (
                    network_ref.clone(),
                    operator_ref.clone(),
                    hook_value(&options.get_mission_code, Some(&view), descriptor.as_ref()),
                    hook_value(&options.get_voiture_number, Some(&view), descriptor.as_ref()),
                    hook_value(&options.get_destination, Some(&view), descriptor.as_ref()),
                    vehicle_ref(source, &network_ref, operator_ref.as_deref(), descriptor.as_ref(), Some(&view)),
                )
            };

            if journey.has_realtime() {
                if options.mode == Mode::NoTu {
                    continue;
                }
            } else {
                match &options.exclude_scheduled {
                    ExcludeScheduled::Always => continue,
                    ExcludeScheduled::When(predicate) if predicate(trip, st.route_of(trip)) => continue,
                    _ => {}
                }
            }

            let service_date = journey.date.to_string();
            let key = match (&descriptor, &trip.block) {
                (Some(descriptor), _) => refs::vehicle_tracking_id(
                    &network_ref,
                    operator_ref.as_deref(),
                    descriptor.id.as_deref().unwrap_or("undefined"),
                ),
                (None, Some(block)) => {
                    refs::service_block_id(&network_ref, operator_ref.as_deref(), block, &service_date)
                }
                (None, None) => refs::service_journey_id(
                    &network_ref,
                    operator_ref.as_deref(),
                    &source.trip_ref_of(&trip.id),
                    &service_date,
                ),
            };
            if active.contains_key(&key) {
                continue;
            }

            let ahead_for_calls = if awaits_departure { f64::INFINITY } else { ahead };
            let Some(start) = active_calls(journey, &st, now, ahead_for_calls, grace) else {
                continue;
            };
            let terminus = journey.calls(&st).last().unwrap();
            let has_ended = now >= effective_arrival(terminus);
            if has_ended
                && journey.last_vehicle_position_at_ms().is_some_and(|last| now - last < VEHICLE_POSITION_RETENTION_MS)
            {
                continue;
            }
            if has_ended && journey.last_published_key().is_some_and(|published| published != key) {
                continue;
            }
            if let Some(block) = &trip.block
                && !has_ended
                && !awaits_departure
            {
                handled_blocks.insert(block.clone());
            }

            let zone = st.time_zone_of(trip).to_owned();
            let temporary = journey.find_temporary_calls(&st, area_of);
            let calls = journey.calls(&st);
            let destination = destination_hook
                .or_else(|| current_call_headsign(calls, now))
                .or_else(|| trip.headsign.as_deref().map(str::to_owned));
            let count = calls.len() - start;
            let published_calls: Vec<PublishedCall> = calls[start..]
                .iter()
                .enumerate()
                .map(|(offset, call)| {
                    serialize_call(
                        &st,
                        source,
                        call,
                        offset == count - 1,
                        &network_ref,
                        &zone,
                        temporary.get(&(start + offset)).copied(),
                    )
                })
                .collect();
            let position = journey.guess_position(&st, now);
            let shape = journey.shape(&st);
            let path = path_ref(&mut paths, &network_ref, shape.as_ref());
            let cancelled_ref = cancelled_path_ref(&mut paths, &network_ref, journey);

            let mut vehicle_journey = VehicleJourney {
                id: key.clone(),
                line: published_line(source, &network_ref, Some(st.route_of(trip)), None),
                direction: direction_of(Some(trip.direction as u32)),
                calls: Some(published_calls),
                destination,
                mission_code,
                voiture_number,
                wheelchair_accessible: wheelchair_accessible(Some(trip), &[descriptor.as_ref()]),
                bikes_allowed: trip.bikes_allowed,
                position,
                path_ref: path,
                cancelled_path_ref: cancelled_ref,
                is_added: None,
                occupancy: None,
                journey_ref: Some(source.journey_ref_of(&network_ref, &trip.id)),
                network_ref,
                operator_ref,
                vehicle_ref: published_vehicle_ref,
                has_real_vehicle: None,
                service_date: Some(service_date),
                updated_at: now_string.clone(),
            };
            if let Some(shape) = shape {
                position_shapes.insert(key.clone(), shape);
            }

            if !accepts(&mut vehicle_journey) {
                continue;
            }
            let entry = Pending { key: key.clone(), journey_key, block: trip.block.clone(), vehicle_journey };
            if has_ended {
                ended.push(entry);
            } else if awaits_departure {
                let block = trip.block.clone().unwrap();
                awaiting.push((entry, block));
            } else {
                active.insert(key.clone(), entry.vehicle_journey);
                computed_publications.insert(key.clone(), journey_key);
                journey.set_last_published_key(key);
            }
        }

        for (entry, block) in awaiting {
            if active.contains_key(&entry.key) || handled_blocks.contains(&block) {
                continue;
            }
            handled_blocks.insert(block);
            computed_publications.insert(entry.key.clone(), entry.journey_key);
            if let Some(journey) = gtfs.journeys.get_mut(&entry.journey_key) {
                journey.set_last_published_key(entry.key.clone());
            }
            active.insert(entry.key, entry.vehicle_journey);
        }

        for entry in ended {
            if active.contains_key(&entry.key) {
                continue;
            }
            if let Some(block) = entry.block {
                if handled_blocks.contains(&block) {
                    continue;
                }
                handled_blocks.insert(block);
            }
            computed_publications.insert(entry.key.clone(), entry.journey_key);
            active.insert(entry.key, entry.vehicle_journey);
        }
    }

    let withdrawn: Vec<String> = state
        .computed_journey_publications
        .iter()
        .filter(|(key, journey_key)| canceled.contains(journey_key) && !active.contains_key(*key))
        .map(|(key, _)| key.clone())
        .collect();

    let gtfs = state.gtfs.as_mut().unwrap();
    for journey in gtfs.journeys.values_mut() {
        journey.release_unmodified_calls(now);
    }

    let mut journeys: Vec<VehicleJourney> = active.into_values().collect();
    let stacked = stack_stopped_positions(&mut journeys, &position_shapes);
    let scattered = scatter_overlapping_positions(&mut journeys, &source.log);

    let compute_ms = started.elapsed().as_millis();
    let mut message = format!(
        "Computed {} journeys, {} paths in {}ms (download {download_ms}ms, compute {compute_ms}ms)",
        journeys.len(),
        paths.len(),
        download_ms + compute_ms
    );
    if scattered > 0 {
        message.push_str(&format!(", {scattered} overlapping positions scattered"));
    }
    if stacked > 0 {
        message.push_str(&format!(", {stacked} stopped positions queued"));
    }
    source.log.info(&message);

    state.last_compute_at_ms = Some(now);
    state.computed_journey_publications = computed_publications;
    state.bearing_tracks = bearing_tracks;

    if options.has_real_vehicles == Some(false) {
        for journey in &mut journeys {
            journey.has_real_vehicle = Some(false);
        }
    }

    ComputeResult { journeys, paths: paths.into_iter().collect(), withdrawn }
}
