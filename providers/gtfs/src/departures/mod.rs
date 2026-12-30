pub mod serve;

use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use serde::Serialize;

use crate::config::{JourneyView, PassedCallDetection};
use crate::journeys::JourneyKey;
use crate::journeys::compute::wheelchair_accessible;
use crate::journeys::journey::{Call, CallStatus, Journey, compute_calls_for_date};
use crate::journeys::published::direction_of;
use crate::source::{Source, SourceState, network_resolver};
use crate::static_gtfs::StaticGtfs;
use crate::static_gtfs::fares::JourneyFares;
use crate::static_gtfs::stop_time_store::{NO_DROP_OFF, NO_PICKUP, call_on_demand};
use crate::util::date::Day;
use crate::util::js::ref_part;
use crate::util::refs::{is_ref_of, local_id_of, published_journey_id};
use crate::util::time::{epoch_ms_from_secs, format_call_time, local_day};

const DEFAULT_HORIZON_MS: i64 = 2 * 60 * 60 * 1000;
const DEFAULT_LIMIT: usize = 15;
const LATE_DEPARTURE_MAX_MS: i64 = 30 * 60 * 1000;
const WINDOW_SLACK_SECS: f64 = 2.0 * 60.0 * 60.0;

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct StopDeparture {
    pub stop_ref: String,
    pub stop_name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub platform_name: Option<String>,
    pub line_ref: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub direction: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub destination: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub origin_name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mission_code: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub journey_number: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub voiture_number: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wheelchair_accessible: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bikes_allowed: Option<bool>,
    pub aimed_time: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub expected_time: Option<String>,
    pub call_status: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub canceled: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub potentially_canceled: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub temporary: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub relocated: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub on_demand: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub realtime: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub origin: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub terminus: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub journey_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub journey_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub service_date: Option<String>,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct ExcludedJourney {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub journey_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub journey_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub service_date: Option<String>,
}

pub struct DepartureQuery<'a> {
    pub stop_ref: Option<&'a str>,
    pub line_refs: Option<&'a [String]>,
    pub arrivals: bool,
}

struct Pending {
    sort_key: i64,
    journey_trip: u32,
    late: bool,
    departure: StopDeparture,
    trip: u32,
    date: Day,
    has_journey: bool,
    destination: Option<String>,
    origin_name: Option<String>,
}

fn lower_bound(stop_time_idx: &[u32], departure_secs: &[u32], start: usize, end: usize, secs: f64) -> usize {
    let (mut low, mut high) = (start, end);
    while low < high {
        let middle = (low + high) / 2;
        if (departure_secs[stop_time_idx[middle] as usize] as f64) < secs {
            low = middle + 1;
        } else {
            high = middle;
        }
    }
    low
}

fn journey_id_of(journey: Option<&Journey>) -> Option<String> {
    journey.and_then(Journey::last_published_key).map(published_journey_id)
}

fn excluded_journey(
    source: &Source,
    journey_id: Option<String>,
    network_ref: &str,
    trip_id: &str,
    date: Day,
) -> ExcludedJourney {
    ExcludedJourney {
        journey_id,
        journey_ref: Some(source.journey_ref_of(network_ref, trip_id)),
        service_date: Some(date.to_string()),
    }
}

fn find_call_for_stop(st: &StaticGtfs, calls: &[Call], stop_id: &str, sequence: u32) -> Option<usize> {
    calls
        .iter()
        .position(|call| call.sequence == sequence && &*st.stop(call.stop).id == stop_id)
        .or_else(|| calls.iter().position(|call| &*st.stop(call.stop).id == stop_id))
}

fn terminus_index(calls: &[Call]) -> Option<usize> {
    calls.iter().rposition(|call| call.status != CallStatus::Skipped)
}

fn origin_index(calls: &[Call]) -> Option<usize> {
    calls.iter().position(|call| call.status != CallStatus::Skipped)
}

fn is_potentially_canceled(source: &Source, st: &StaticGtfs, journey: &Journey, now: i64) -> Option<bool> {
    let hook = source.options.is_potentially_canceled.as_ref()?;
    hook(&JourneyView { gtfs: st, journey }, now).then_some(true)
}

pub fn compute_stop_departures(
    source: &Source,
    state: &mut SourceState,
    area_id: &str,
    now: i64,
    query: &DepartureQuery,
) -> (Vec<StopDeparture>, Vec<ExcludedJourney>) {
    let canceled_keys = &state.canceled_journey_keys;
    let modified_keys: Vec<JourneyKey> = state.modified_journey_keys.iter().copied().collect();
    let realtime_area = state.realtime_stop_areas.get(area_id).cloned();
    let Some(gtfs) = state.gtfs.as_mut() else {
        return (Vec::new(), Vec::new());
    };
    let st = gtfs.st.clone();
    let Some(stop_area) = realtime_area.as_ref().or_else(|| st.stop_areas.get(area_id)) else {
        return (Vec::new(), Vec::new());
    };
    let (range_start, range_end) = st.stop_index.range_of(area_id).unwrap_or((0, 0));
    let arrivals = query.arrivals;
    let store = &st.store;

    let reference_zone: String = if range_end > range_start {
        let trip = store.trip_of(st.stop_index.stop_time_at(range_start));
        if st.trip_valid[trip as usize] { Some(st.time_zone_of(st.trip(trip)).to_owned()) } else { None }
    } else {
        None
    }
    .or_else(|| st.routes.first().map(|route| st.agencies[route.agency as usize].time_zone.to_string()))
    .unwrap_or_else(|| "UTC".to_owned());

    let until = now + DEFAULT_HORIZON_MS;
    let follows_vehicle = source.options.passed_call_detection == PassedCallDetection::Vehicle;
    let today = local_day(&reference_zone, now);
    let dates = [today.add(-1), today, today.add(1)];

    let only_route_refs: Option<HashSet<String>> = query.line_refs.and_then(|line_refs| {
        if line_refs.iter().all(|line_ref| is_ref_of(line_ref, "Line")) {
            Some(line_refs.iter().filter_map(|line_ref| local_id_of(line_ref, "Line").map(str::to_owned)).collect())
        } else {
            None
        }
    });
    let is_other_line = |trip: u32| {
        only_route_refs
            .as_ref()
            .is_some_and(|refs| !refs.contains(&ref_part(&source.line_ref_id_of(&st.route_of(st.trip(trip)).id))))
    };
    let mut static_network = network_resolver(source, &st);

    let only_stop_ids: Option<HashSet<u32>> = query.stop_ref.map(|stop_ref| {
        let local = local_id_of(stop_ref, "StopPoint");
        stop_area
            .stops
            .iter()
            .copied()
            .filter(|&stop| Some(ref_part(&source.stop_ref_id_of(&st.stop(stop).id)).as_str()) == local)
            .collect()
    });
    if only_stop_ids.as_ref().is_some_and(|ids| ids.is_empty()) {
        return (Vec::new(), Vec::new());
    }

    let mut excluded: Vec<ExcludedJourney> = Vec::new();
    let area_stops: HashSet<u32> = stop_area.stops.iter().copied().collect();
    let area_of = |stop: u32| area_stops.contains(&stop).then_some(0u32);
    let mut emitted: HashSet<(JourneyKey, u32)> = HashSet::new();
    let mut departures: Vec<Pending> = Vec::new();

    for &date in &dates {
        let midnight = epoch_ms_from_secs(date, 0, &reference_zone);
        let from_secs = (now - midnight) as f64 / 1000.0 - WINDOW_SLACK_SECS;
        let until_secs = (until - midnight) as f64 / 1000.0 + WINDOW_SLACK_SECS;
        if until_secs < 0.0 {
            continue;
        }
        let mut position =
            lower_bound(&st.stop_index.stop_time_idx, &store.departure_secs, range_start, range_end, from_secs);
        while position < range_end {
            let stop_time_idx = st.stop_index.stop_time_at(position);
            position += 1;
            if store.departure_secs[stop_time_idx as usize] as f64 > until_secs {
                break;
            }
            let trip_idx = store.trip_of(stop_time_idx);
            if !st.trip_valid[trip_idx as usize] || is_other_line(trip_idx) {
                continue;
            }
            let trip = st.trip(trip_idx);
            let flags = store.flags(stop_time_idx, trip_idx);
            if flags & (if arrivals { NO_DROP_OFF } else { NO_PICKUP }) != 0 {
                continue;
            }
            let start = st.stop_time_start(trip_idx);
            let last = start + st.stop_time_count(trip_idx) - 1;
            let at_theoretical_terminus = stop_time_idx == if arrivals { start } else { last };
            if at_theoretical_terminus && !arrivals {
                continue;
            }
            if !st.service_of(trip).runs_on(date) {
                continue;
            }
            let stop_idx = store.stop_index(stop_time_idx, trip_idx);
            let stop = st.stop(stop_idx);
            let zone = st.time_zone_of(trip);
            let aimed = epoch_ms_from_secs(
                date,
                if arrivals {
                    store.arrival_secs[stop_time_idx as usize]
                } else {
                    store.departure_secs[stop_time_idx as usize]
                },
                zone,
            );
            let journey_trip = st.trip_by_id.get(&trip.id).copied().unwrap_or(trip_idx);
            let key = JourneyKey { date, trip: journey_trip };
            let canceled = canceled_keys.contains(&key);
            let mut journey = if canceled { None } else { gtfs.journeys.get_mut(&key) };

            let modified = journey.as_ref().is_some_and(|journey| journey.has_modifications());
            let call_index = match journey.as_deref_mut() {
                Some(journey) if journey.has_realtime() || modified || journey.last_trip_update_at_ms().is_some() => {
                    let sequence = store.sequence(stop_time_idx, trip_idx);
                    find_call_for_stop(&st, journey.calls(&st), &stop.id, sequence)
                }
                _ => None,
            };
            if modified && call_index.is_none() {
                continue;
            }
            let temporary = match journey.as_deref_mut() {
                Some(journey) if call_index.is_some() => journey.find_temporary_calls(&st, area_of),
                _ => HashMap::new(),
            };
            let calls = journey.as_ref().and_then(|journey| journey.materialized_calls());
            let call = call_index.and_then(|index| calls.and_then(|calls| calls.get(index)));

            let network_of =
                |journey: Option<&Journey>, static_network: &mut dyn FnMut(u32) -> Option<String>| match journey {
                    Some(journey) => source.journey_network_ref(&st, journey),
                    None => static_network(trip_idx),
                };

            if at_theoretical_terminus {
                if let Some(network_ref) = network_of(journey.as_deref(), &mut static_network) {
                    excluded.push(excluded_journey(
                        source,
                        journey_id_of(journey.as_deref()),
                        &network_ref,
                        &trip.id,
                        date,
                    ));
                }
                continue;
            }

            if only_stop_ids.is_none()
                && call.is_some_and(|call| call.status == CallStatus::Skipped)
                && temporary.values().any(|relocated| *relocated)
            {
                continue;
            }

            let served_stop = call.and_then(|call| call.assigned_stop).unwrap_or(stop_idx);
            if only_stop_ids.as_ref().is_some_and(|ids| !ids.contains(&served_stop)) {
                continue;
            }

            if let (Some(index), Some(calls)) = (call_index, calls) {
                let boundary = if arrivals { origin_index(calls) } else { terminus_index(calls) };
                if boundary == Some(index) {
                    if arrivals && let Some(network_ref) = network_of(journey.as_deref(), &mut static_network) {
                        excluded.push(excluded_journey(
                            source,
                            journey_id_of(journey.as_deref()),
                            &network_ref,
                            &trip.id,
                            date,
                        ));
                    }
                    continue;
                }
            }

            let Some(network_ref) = network_of(journey.as_deref(), &mut static_network) else {
                continue;
            };
            let stop_ref = source.stop_ref_of(&network_ref, &st.stop(served_stop).id);
            let origin = if arrivals {
                None
            } else {
                Some(match (call_index, calls) {
                    (Some(index), Some(calls)) => origin_index(calls) == Some(index),
                    _ => stop_time_idx == start,
                })
            };
            let expected = call.and_then(|call| if arrivals { call.expected_arrival } else { call.expected_departure });
            let effective = expected.unwrap_or(aimed);
            if effective > until {
                continue;
            }
            let late = effective < now;
            if late && !(origin == Some(true) && follows_vehicle && now - effective <= LATE_DEPARTURE_MAX_MS) {
                continue;
            }
            let terminus = if arrivals {
                Some(match (call_index, calls) {
                    (Some(index), Some(calls)) => terminus_index(calls) == Some(index),
                    _ => stop_time_idx == last,
                })
            } else {
                None
            };

            let descriptor = journey.as_ref().and_then(|journey| journey.vehicle_descriptor());
            let destination = call
                .and_then(|call| call.headsign.as_deref().filter(|headsign| !headsign.is_empty()).map(str::to_owned))
                .or_else(|| store.stop_headsign(stop_time_idx, trip_idx).map(|headsign| headsign.to_string()))
                .or_else(|| trip.headsign.as_deref().map(str::to_owned))
                .or_else(|| Some(st.stop(store.stop_index(last, trip_idx)).name.to_string()));
            let origin_name = if arrivals {
                calls
                    .and_then(|calls| origin_index(calls).map(|index| st.stop(calls[index].stop).name.to_string()))
                    .or_else(|| Some(st.stop(store.stop_index(start, trip_idx)).name.to_string()))
            } else {
                None
            };
            let call_flags = call.map(|call| call.flags).unwrap_or(flags);
            let platform = call.and_then(|call| call.platform.clone()).or_else(|| stop.platform_code.clone());

            emitted.insert((key, stop_idx));
            let temporary_call = call_index.and_then(|index| temporary.get(&index).copied());
            let potentially_canceled = match journey.as_deref() {
                Some(journey) if !canceled => is_potentially_canceled(source, &st, journey, now),
                _ => None,
            };
            departures.push(Pending {
                sort_key: effective,
                late,
                trip: trip_idx,
                journey_trip,
                date,
                has_journey: journey.is_some(),
                destination,
                origin_name,
                departure: StopDeparture {
                    stop_ref,
                    stop_name: st.stop(served_stop).name.to_string(),
                    platform_name: platform.map(|platform| platform.to_string()),
                    line_ref: source.line_ref_of(&network_ref, &st.route_of(trip).id),
                    direction: direction_of(Some(trip.direction as u32)),
                    destination: None,
                    origin_name: None,
                    mission_code: None,
                    journey_number: None,
                    voiture_number: None,
                    wheelchair_accessible: wheelchair_accessible(Some(trip), &[descriptor]),
                    bikes_allowed: trip.bikes_allowed,
                    aimed_time: format_call_time(aimed, stop.time_zone.as_deref(), zone),
                    expected_time: expected.map(|time| format_call_time(time, stop.time_zone.as_deref(), zone)),
                    call_status: if canceled {
                        "SKIPPED"
                    } else {
                        call.map(|call| call.status.as_str()).unwrap_or("SCHEDULED")
                    },
                    canceled: canceled.then_some(true),
                    potentially_canceled,
                    temporary: temporary_call.map(|_| true),
                    relocated: temporary_call.filter(|relocated| *relocated),
                    on_demand: if arrivals { None } else { call_on_demand(call_flags) },
                    realtime: journey.as_ref().is_some_and(|journey| journey.has_realtime()).then_some(true),
                    origin,
                    terminus,
                    journey_id: journey_id_of(journey.as_deref()),
                    journey_ref: Some(source.journey_ref_of(&network_ref, &trip.id)),
                    service_date: Some(date.to_string()),
                },
            });
        }
    }

    for key in modified_keys {
        if canceled_keys.contains(&key) {
            continue;
        }
        let Some(journey) = gtfs.journeys.get_mut(&key) else {
            continue;
        };
        let trip_idx = journey.trip;
        if is_other_line(trip_idx) {
            continue;
        }
        let trip = st.trip(trip_idx);
        let zone = st.time_zone_of(trip);
        let temporary = journey.find_temporary_calls(&st, area_of);
        let network = source.journey_network_ref(&st, journey);
        let descriptor = journey.vehicle_descriptor().cloned();
        let journey_id = journey_id_of(Some(journey));
        let realtime = journey.has_realtime();
        journey.calls(&st);
        let journey: &Journey = journey;
        let calls = journey.materialized_calls().unwrap();
        let origin_call = origin_index(calls);
        let terminus_call = terminus_index(calls);
        for (index, call) in calls.iter().enumerate() {
            if !area_stops.contains(&call.stop) {
                continue;
            }
            if arrivals {
                if index == 0 || Some(index) == origin_call {
                    if let Some(network_ref) = &network {
                        excluded.push(excluded_journey(source, journey_id.clone(), network_ref, &trip.id, key.date));
                    }
                    continue;
                }
                if call.flags & NO_DROP_OFF != 0 {
                    continue;
                }
            } else if index == calls.len() - 1 || Some(index) == terminus_call || call.flags & NO_PICKUP != 0 {
                continue;
            }
            if emitted.contains(&(key, call.stop)) {
                continue;
            }
            if only_stop_ids.is_none()
                && call.status == CallStatus::Skipped
                && temporary.values().any(|relocated| *relocated)
            {
                continue;
            }
            let served_stop = call.assigned_stop.unwrap_or(call.stop);
            if only_stop_ids.as_ref().is_some_and(|ids| !ids.contains(&served_stop)) {
                continue;
            }
            let Some(network_ref) = &network else {
                continue;
            };
            let aimed = if arrivals { call.aimed_arrival } else { call.aimed_departure };
            let expected = if arrivals { call.expected_arrival } else { call.expected_departure };
            let effective = expected.unwrap_or(aimed);
            if effective > until {
                continue;
            }
            let late = effective < now;
            if late && !(Some(index) == origin_call && follows_vehicle && now - effective <= LATE_DEPARTURE_MAX_MS) {
                continue;
            }
            let stop = st.stop(call.stop);
            let temporary_call = temporary.get(&index).copied();
            let potentially_canceled = is_potentially_canceled(source, &st, journey, now);
            departures.push(Pending {
                sort_key: effective,
                late,
                trip: trip_idx,
                journey_trip: trip_idx,
                date: key.date,
                has_journey: true,
                destination: call
                    .headsign
                    .as_deref()
                    .filter(|headsign| !headsign.is_empty())
                    .map(str::to_owned)
                    .or_else(|| trip.headsign.as_deref().map(str::to_owned))
                    .or_else(|| terminus_call.map(|terminus| st.stop(calls[terminus].stop).name.to_string())),
                origin_name: if arrivals {
                    origin_call.map(|origin| st.stop(calls[origin].stop).name.to_string())
                } else {
                    None
                },
                departure: StopDeparture {
                    stop_ref: source.stop_ref_of(network_ref, &st.stop(served_stop).id),
                    stop_name: st.stop(served_stop).name.to_string(),
                    platform_name: call
                        .platform
                        .clone()
                        .or_else(|| stop.platform_code.clone())
                        .map(|platform| platform.to_string()),
                    line_ref: source.line_ref_of(network_ref, &st.route_of(trip).id),
                    direction: direction_of(Some(trip.direction as u32)),
                    destination: None,
                    origin_name: None,
                    mission_code: None,
                    journey_number: None,
                    voiture_number: None,
                    wheelchair_accessible: wheelchair_accessible(Some(trip), &[descriptor.as_ref()]),
                    bikes_allowed: trip.bikes_allowed,
                    aimed_time: format_call_time(aimed, stop.time_zone.as_deref(), zone),
                    expected_time: expected.map(|time| format_call_time(time, stop.time_zone.as_deref(), zone)),
                    call_status: call.status.as_str(),
                    canceled: None,
                    potentially_canceled,
                    temporary: temporary_call.map(|_| true),
                    relocated: temporary_call.filter(|relocated| *relocated),
                    on_demand: if arrivals { None } else { call_on_demand(call.flags) },
                    realtime: realtime.then_some(true),
                    origin: if arrivals { None } else { Some(Some(index) == origin_call) },
                    terminus: if arrivals { Some(Some(index) == terminus_call) } else { None },
                    journey_id: journey_id.clone(),
                    journey_ref: Some(source.journey_ref_of(network_ref, &trip.id)),
                    service_date: Some(key.date.to_string()),
                },
            });
        }
    }

    departures.sort_by_key(|pending| pending.sort_key);

    let only_line_refs: Option<HashSet<&str>> =
        query.line_refs.map(|line_refs| line_refs.iter().map(String::as_str).collect());
    let options = &source.options;
    let mut kept = Vec::new();
    let mut kept_on_time = 0;
    let mut scheduled_cache: HashMap<(Day, u32), Journey> = HashMap::new();
    for pending in departures {
        if kept_on_time >= DEFAULT_LIMIT {
            break;
        }
        if only_line_refs.as_ref().is_some_and(|refs| !refs.contains(pending.departure.line_ref.as_str())) {
            continue;
        }
        let key = JourneyKey { date: pending.date, trip: pending.journey_trip };
        let journey: &Journey = if pending.has_journey {
            &gtfs.journeys[&key]
        } else {
            scheduled_cache
                .entry((pending.date, pending.trip))
                .or_insert_with(|| Journey::scheduled(&st, pending.trip, pending.date, true).unwrap())
        };
        let view = JourneyView { gtfs: &st, journey };
        let descriptor = journey.vehicle_descriptor();
        let mut departure = pending.departure;
        departure.destination =
            options.get_destination.as_ref().and_then(|hook| hook(Some(&view), descriptor)).or(pending.destination);
        departure.origin_name = pending.origin_name;
        departure.mission_code = options.get_mission_code.as_ref().and_then(|hook| hook(Some(&view), descriptor));
        departure.journey_number = if !options.has_real_vehicles {
            options.get_vehicle_ref.as_ref().and_then(|hook| hook(descriptor, Some(&view)))
        } else {
            None
        };
        departure.voiture_number = options.get_voiture_number.as_ref().and_then(|hook| hook(Some(&view), descriptor));
        if let Some(map) = &options.map_stop_departure {
            departure = map(departure, &view);
        }
        kept.push(departure);
        if !pending.late {
            kept_on_time += 1;
        }
    }
    (kept, excluded)
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct JourneyCallsReplyCall {
    pub aimed_time: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub expected_time: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub aimed_arrival_time: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub expected_arrival_time: Option<String>,
    pub stop_ref: String,
    pub stop_name: String,
    pub stop_order: u32,
    pub call_status: &'static str,
}

pub struct ComputedJourney {
    pub calls: Vec<JourneyCallsReplyCall>,
    pub fares: Option<JourneyFares>,
}

pub fn compute_journey_calls(
    sources: &[Arc<Source>],
    journey_ref: &str,
    service_date: &str,
    with_fares: bool,
) -> anyhow::Result<Option<ComputedJourney>> {
    const INFIX: &str = ":ServiceJourney:";
    let (Some(infix_index), Some(trip_ref)) = (journey_ref.find(INFIX), local_id_of(journey_ref, "ServiceJourney"))
    else {
        return Ok(None);
    };
    let network_ref = &journey_ref[..infix_index];
    let date = Day::parse(service_date).ok_or_else(|| anyhow::anyhow!("Invalid service date '{service_date}'"))?;

    for source in sources {
        let mut state = source.state.lock().unwrap();
        let Some(gtfs) = state.gtfs.as_mut() else {
            continue;
        };
        let st = gtfs.st.clone();
        let Some(trip) = find_trip(source, &st, trip_ref) else {
            continue;
        };
        let key = JourneyKey { date, trip };
        let zone = st.time_zone_of(st.trip(trip)).to_owned();
        let calls: Vec<Call> = match gtfs.journeys.get_mut(&key) {
            Some(journey) => {
                if source.journey_network_ref(&st, journey).as_deref() != Some(network_ref) {
                    continue;
                }
                journey.calls(&st).clone()
            }
            None => {
                let Some(journey) = Journey::scheduled(&st, trip, date, false) else {
                    continue;
                };
                if source.journey_network_ref(&st, &journey).as_deref() != Some(network_ref) {
                    continue;
                }
                compute_calls_for_date(&st, trip, date)
            }
        };
        let count = calls.len();
        let fares = st
            .fares
            .as_ref()
            .filter(|_| with_fares)
            .and_then(|fares| fares.of_journey(&st, st.trip(trip), &calls, &zone));
        return Ok(Some(ComputedJourney {
            fares,
            calls: calls
                .iter()
                .enumerate()
                .map(|(index, call)| {
                    let is_last = index == count - 1;
                    let stop = st.stop(call.stop);
                    let aimed = if is_last { call.aimed_arrival } else { call.aimed_departure };
                    let expected = if is_last { call.expected_arrival } else { call.expected_departure };
                    let dwell = !is_last && call.has_dwell();
                    let format = |time| format_call_time(time, stop.time_zone.as_deref(), &zone);
                    JourneyCallsReplyCall {
                        aimed_time: format(aimed),
                        expected_time: expected.map(format),
                        aimed_arrival_time: dwell.then(|| format(call.aimed_arrival)),
                        expected_arrival_time: call.expected_arrival.filter(|_| dwell).map(format),
                        stop_ref: source.stop_ref_of(network_ref, &st.stop(call.assigned_stop.unwrap_or(call.stop)).id),
                        stop_name: stop.name.to_string(),
                        stop_order: call.sequence,
                        call_status: call.status.as_str(),
                    }
                })
                .collect(),
        }));
    }
    Ok(None)
}

fn find_trip(source: &Source, st: &StaticGtfs, trip_ref: &str) -> Option<u32> {
    if let Some(&direct) = st.trip_by_id.get(trip_ref)
        && ref_part(&source.trip_ref_of(&st.trip(direct).id)) == trip_ref
    {
        return Some(direct);
    }
    if source.options.map_trip_ref.is_none() && !trip_ref.contains('x') {
        return None;
    }
    st.trip_ref_index
        .get_or_init(|| st.valid_trips().map(|trip| (ref_part(&source.trip_ref_of(&st.trip(trip).id)), trip)).collect())
        .get(trip_ref)
        .copied()
}
