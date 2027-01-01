use std::collections::{BTreeMap, BTreeSet, HashMap, HashSet};

use indexmap::IndexMap;
use redis::aio::ConnectionManager;
use serde::Serialize;

use std::sync::Arc;

use crate::config::JourneyView;
use crate::journeys::journey::{Call, CallModification, CallStatus, Journey};
use crate::journeys::published::direction_of;
use crate::source::{Source, network_resolver};
use crate::static_gtfs::stop_time_store::NO_PICKUP;
use crate::static_gtfs::{RouteType, StaticGtfs, StopArea};
use crate::util::js::locale_compare;
use crate::util::json::to_json;
use crate::util::refs::stop_area_ref;
use crate::util::time::{instant_string, local_day, now_ms};

const CHUNK_SIZE: usize = 500;
const REFRESH_MS: i64 = 3_600_000;
const STOP_AREA_TTL_SECONDS: u64 = 172_800;
const STOP_AREAS_GEO_KEY: &str = "stop-areas:geo";
const MIN_DESTINATION_SHARE: f64 = 0.1;
const STOP_AREA_MODES: [&str; 5] = ["RAIL", "SUBWAY", "TRAMWAY", "BUS", "FUNICULAR"];

fn mode_of(route_type: RouteType) -> &'static str {
    let name = route_type.as_str();
    STOP_AREA_MODES.iter().copied().find(|mode| *mode == name).unwrap_or("BUS")
}

fn rank(mode: &str) -> usize {
    STOP_AREA_MODES.iter().position(|candidate| *candidate == mode).unwrap_or(usize::MAX)
}

fn heaviest(a: &'static str, b: &'static str) -> &'static str {
    if rank(a) <= rank(b) { a } else { b }
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct LineDestinations {
    line_ref: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    direction: Option<&'static str>,
    destinations: Vec<String>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct StopPoint {
    #[serde(rename = "ref")]
    reference: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    name: Option<String>,
    latitude: f64,
    longitude: f64,
    #[serde(skip_serializing_if = "Option::is_none")]
    platform_code: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    code: Option<String>,
    mode: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    wheelchair_boarding: Option<bool>,
    line_refs: Vec<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    line_destinations: Option<Vec<LineDestinations>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    temporary: Option<bool>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct StopAreaManifest {
    #[serde(rename = "ref")]
    reference: String,
    name: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    code: Option<String>,
    latitude: f64,
    longitude: f64,
    network_ref: String,
    network_refs: Vec<String>,
    stop_refs: Vec<String>,
    stop_points: Vec<StopPoint>,
    provider_id: String,
    source_id: String,
    line_refs: Vec<String>,
    mode: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    arrivals: Option<bool>,
    updated_at: String,
}

struct AreaService {
    course_count_by_network: IndexMap<String, usize>,
    line_refs: BTreeSet<String>,
    mode: &'static str,
}

pub(crate) struct ServedCall {
    area: Arc<str>,
    stop: u32,
    route: u32,
    network_ref: Option<String>,
    direction: u8,
    destination: Option<String>,
    imminent: bool,
}

#[derive(PartialEq, Eq, Hash)]
struct TripGroup {
    pattern: u32,
    route: u32,
    direction: u8,
    headsign: Option<Arc<str>>,
    network_ref: String,
}

struct GroupedTrips {
    sample: u32,
    count: usize,
}

type TripsByDirection = [usize; 2];
type DestinationCounts = BTreeMap<String, HashMap<String, TripsByDirection>>;

const REALTIME_LINE_HORIZON_MS: i64 = 24 * 3600 * 1000;

pub fn collect_realtime_stop_areas(
    st: &StaticGtfs,
    journeys: &mut IndexMap<crate::journeys::JourneyKey, crate::journeys::journey::Journey>,
    keys: &indexmap::IndexSet<crate::journeys::JourneyKey>,
) -> IndexMap<Arc<str>, StopArea> {
    let mut areas: IndexMap<Arc<str>, StopArea> = IndexMap::new();
    for key in keys {
        let Some(journey) = journeys.get_mut(key) else {
            continue;
        };
        for call in journey.calls(st).iter() {
            if call.status == crate::journeys::journey::CallStatus::Skipped || st.is_static_stop(call.stop) {
                continue;
            }
            let stop = st.stop(call.stop);
            let station = stop.parent_station_id.as_deref().and_then(|parent| st.stop_areas.get(parent));
            if let Some(station) = station {
                let current =
                    areas.get(&station.id).map(|area| area.stops.clone()).unwrap_or_else(|| station.stops.clone());
                if current.iter().any(|&member| st.stop(member).id == stop.id) {
                    continue;
                }
                let mut stops = current;
                stops.push(call.stop);
                areas.insert(
                    station.id.clone(),
                    StopArea {
                        id: station.id.clone(),
                        name: station.name.clone(),
                        code: station.code.clone(),
                        latitude: station.latitude,
                        longitude: station.longitude,
                        stops,
                    },
                );
                continue;
            }
            if areas.contains_key(&stop.id) {
                continue;
            }
            areas.insert(
                stop.id.clone(),
                StopArea {
                    id: stop.id.clone(),
                    name: stop.name.clone(),
                    code: stop.code.clone(),
                    latitude: stop.latitude,
                    longitude: stop.longitude,
                    stops: vec![call.stop],
                },
            );
        }
    }
    areas
}

fn realtime_area_id(st: &StaticGtfs, realtime: &IndexMap<Arc<str>, StopArea>, stop: u32) -> Option<Arc<str>> {
    let id = &st.stop(stop).id;
    for (area_id, area) in realtime {
        if area.stops.iter().any(|&member| st.stop(member).id == *id) {
            return Some(area_id.clone());
        }
    }
    st.area_of(stop).map(|index| st.stop_areas.get_index(index as usize).unwrap().0.clone())
}

pub fn realtime_area_key(st: &StaticGtfs, realtime: &IndexMap<Arc<str>, StopArea>, stop: u32) -> Option<u32> {
    let id = &st.stop(stop).id;
    for (position, (area_id, area)) in realtime.iter().enumerate() {
        if area.stops.iter().any(|&member| st.stop(member).id == *id) {
            return Some(match st.stop_areas.get_index_of(area_id) {
                Some(index) => index as u32,
                None => (st.stop_areas.len() + position) as u32,
            });
        }
    }
    st.area_of(stop)
}

pub(crate) fn realtime_served_calls(
    source: &Source,
    state: &mut crate::source::SourceState,
    now: i64,
) -> Vec<ServedCall> {
    let keys: Vec<_> = state.modified_journey_keys.iter().copied().collect();
    let state_areas = state.realtime_stop_areas.clone();
    let Some(gtfs) = state.gtfs.as_mut() else {
        return Vec::new();
    };
    let st = gtfs.st.clone();
    let mut served = Vec::new();
    for key in keys {
        let Some(journey) = gtfs.journeys.get_mut(&key) else {
            continue;
        };
        let is_added =
            |call: &Call| call.modification == Some(CallModification::Added) && call.status != CallStatus::Skipped;
        if !journey.calls(&st).iter().any(is_added) {
            continue;
        }
        let network_ref = source.journey_network_ref(&st, journey);
        let trip = st.trip(journey.trip);
        let view = JourneyView { gtfs: &st, journey };
        let announced = source.options.get_destination.as_ref().and_then(|hook| hook(Some(&view), None));
        let calls = view.calls();
        let terminus = calls.iter().rposition(|call| call.status != CallStatus::Skipped);
        for (index, call) in calls.iter().enumerate() {
            if !is_added(call) {
                continue;
            }
            let Some(area) = realtime_area_id(&st, &state_areas, call.stop) else {
                continue;
            };
            let delay = call.departure_ms() - now;
            let can_board = Some(index) != terminus && call.flags & NO_PICKUP == 0;
            let destination = can_board.then(|| {
                announced
                    .clone()
                    .or_else(|| call.headsign.as_deref().filter(|headsign| !headsign.is_empty()).map(str::to_owned))
                    .or_else(|| trip.headsign.as_deref().map(str::to_owned))
                    .or_else(|| terminus.map(|terminus| st.stop(calls[terminus].stop).name.to_string()))
            });
            served.push(ServedCall {
                area,
                stop: call.stop,
                route: trip.route,
                network_ref: network_ref.clone(),
                direction: trip.direction,
                destination: destination.flatten(),
                imminent: (0..=REALTIME_LINE_HORIZON_MS).contains(&delay),
            });
        }
    }
    served
}

pub fn realtime_service_fingerprint(source: &Source, state: &mut crate::source::SourceState) -> String {
    let served = realtime_served_calls(source, state, now_ms());
    match state.gtfs.as_ref() {
        Some(gtfs) => fingerprint(&gtfs.st, &state.realtime_stop_areas, &served),
        None => String::new(),
    }
}

fn fingerprint(st: &StaticGtfs, realtime_areas: &IndexMap<Arc<str>, StopArea>, served: &[ServedCall]) -> String {
    let mut entries: BTreeSet<String> = BTreeSet::new();
    for area in realtime_areas.values() {
        for &stop in &area.stops {
            entries.insert(format!("{}:{}", area.id, st.stop(stop).id));
        }
    }
    for call in served {
        let entry = format!("{}:{}", st.stop(call.stop).id, st.routes[call.route as usize].id);
        if call.imminent {
            entries.insert(format!("{entry}:imminent"));
        }
        entries.insert(entry);
    }
    entries.into_iter().collect::<Vec<_>>().join("|")
}

fn count_destinations(
    source: &Source,
    st: &StaticGtfs,
    groups: &HashMap<TripGroup, GroupedTrips>,
    now: i64,
) -> HashMap<u32, DestinationCounts> {
    let mut counts: HashMap<u32, DestinationCounts> = HashMap::new();
    for (group, trips) in groups {
        let trip = trips.sample;
        let start = st.stop_time_start(trip);
        let Some(last) = (start + st.stop_time_count(trip)).checked_sub(1).filter(|last| *last >= start) else {
            continue;
        };
        let line_ref = source.line_ref_of(&group.network_ref, &st.routes[group.route as usize].id);
        let journey = Journey::scheduled(st, trip, local_day(st.time_zone_of(st.trip(trip)), now), true).unwrap();
        let view = JourneyView { gtfs: st, journey: &journey };
        let announced = source.options.get_destination.as_ref().and_then(|hook| hook(Some(&view), None));
        for index in start..=last {
            let stop = st.store.stop_index(index, trip);
            let destinations = counts.entry(stop).or_default();
            if index == last || st.store.flags(index, trip) & NO_PICKUP != 0 {
                continue;
            }
            let destination = announced
                .clone()
                .or_else(|| st.store.stop_headsign(index, trip).map(|headsign| headsign.to_string()))
                .or_else(|| group.headsign.as_deref().map(str::to_owned))
                .unwrap_or_else(|| st.stop(st.store.stop_index(last, trip)).name.to_string());
            let counts = destinations.entry(line_ref.clone()).or_default().entry(destination).or_default();
            counts[usize::from(group.direction == 1)] += trips.count;
        }
    }
    counts
}

fn main_destinations(line_ref: &str, counts: HashMap<String, TripsByDirection>) -> Vec<LineDestinations> {
    let mut destinations: Vec<(String, usize, usize)> = counts
        .into_iter()
        .filter(|(name, _)| !name.is_empty())
        .map(|(name, [outbound, inbound])| (name, usize::from(inbound > outbound), outbound + inbound))
        .collect();
    let highest = destinations.iter().map(|(_, _, count)| *count).max().unwrap_or(0);
    destinations.retain(|(_, _, count)| *count as f64 >= highest as f64 * MIN_DESTINATION_SHARE);
    destinations.sort_by(|(a, _, count_a), (b, _, count_b)| count_b.cmp(count_a).then_with(|| locale_compare(a, b)));
    [0, 1]
        .into_iter()
        .map(|direction| LineDestinations {
            line_ref: line_ref.to_owned(),
            direction: direction_of(Some(direction as u32)),
            destinations: destinations
                .iter()
                .filter(|(_, main_direction, _)| *main_direction == direction)
                .map(|(name, _, _)| name.clone())
                .collect(),
        })
        .filter(|line| !line.destinations.is_empty())
        .collect()
}

fn line_destinations_of(
    members: &[u32],
    stop_destinations: &HashMap<u32, DestinationCounts>,
) -> Option<Vec<LineDestinations>> {
    let mut merged: Option<DestinationCounts> = None;
    for counts in members.iter().filter_map(|stop| stop_destinations.get(stop)) {
        let merged = merged.get_or_insert_default();
        for (line_ref, destinations) in counts {
            let line = merged.entry(line_ref.clone()).or_default();
            for (destination, trips) in destinations {
                let merged_trips = line.entry(destination.clone()).or_default();
                merged_trips[0] += trips[0];
                merged_trips[1] += trips[1];
            }
        }
    }
    Some(merged?.into_iter().flat_map(|(line_ref, counts)| main_destinations(&line_ref, counts)).collect())
}

#[allow(clippy::too_many_arguments)]
fn build_stop_points(
    source: &Source,
    st: &StaticGtfs,
    area: &StopArea,
    network_ref: &str,
    stops: &[u32],
    stop_modes: &HashMap<u32, &'static str>,
    area_mode: &'static str,
    stop_line_refs: &HashMap<u32, BTreeSet<String>>,
    stop_destinations: &HashMap<u32, DestinationCounts>,
    temporary_stops: &HashSet<u32>,
) -> Vec<StopPoint> {
    let mut by_ref: IndexMap<String, Vec<u32>> = IndexMap::new();
    for &stop in stops {
        by_ref.entry(source.stop_ref_of(network_ref, &st.stop(stop).id)).or_default().push(stop);
    }
    by_ref
        .into_iter()
        .map(|(reference, members)| {
            let mode_of_stop = |stop: u32| stop_modes.get(&stop).copied().unwrap_or(area_mode);
            let first = members[0];
            let mut leading = first;
            let mut mode = mode_of_stop(leading);
            for &stop in &members[1..] {
                let stop_mode = mode_of_stop(stop);
                if heaviest(mode, stop_mode) != mode {
                    leading = stop;
                    mode = stop_mode;
                }
            }
            let first_wheelchair = st.stop(first).wheelchair_boarding;
            let wheelchair = if members[1..].iter().all(|&stop| st.stop(stop).wheelchair_boarding == first_wheelchair) {
                first_wheelchair
            } else {
                None
            };
            let line_refs: BTreeSet<String> = members
                .iter()
                .filter_map(|stop| stop_line_refs.get(stop))
                .flat_map(|refs| refs.iter().cloned())
                .collect();
            let stop = st.stop(leading);
            StopPoint {
                reference,
                name: (*stop.name != *area.name).then(|| stop.name.to_string()),
                latitude: stop.latitude,
                longitude: stop.longitude,
                platform_code: stop.platform_code.as_deref().map(str::to_owned),
                code: stop.code.as_deref().map(str::to_owned),
                mode,
                wheelchair_boarding: wheelchair,
                line_refs: line_refs.into_iter().collect(),
                line_destinations: line_destinations_of(&members, stop_destinations),
                temporary: members.iter().all(|stop| temporary_stops.contains(stop)).then_some(true),
            }
        })
        .collect()
}

pub(crate) fn build_manifests(
    source: &Source,
    st: &StaticGtfs,
    realtime_areas: &IndexMap<Arc<str>, StopArea>,
    served_calls: &[ServedCall],
    provider_id: &str,
    updated_at_ms: i64,
) -> Vec<StopAreaManifest> {
    let updated_at = instant_string(updated_at_ms);
    let mut network_of = network_resolver(source, st);
    let mut ongoing_by_service: HashMap<u32, bool> = HashMap::new();
    let mut is_ongoing = |trip: u32| {
        let record = st.trip(trip);
        *ongoing_by_service.entry(record.service).or_insert_with(|| {
            let today = local_day(st.time_zone_of(record), updated_at_ms);
            st.service_of(record).runs_on_or_after(today)
        })
    };

    let mut services: HashMap<String, AreaService> = HashMap::new();
    let mut stop_modes: HashMap<u32, &'static str> = HashMap::new();
    let mut stop_line_refs: HashMap<u32, BTreeSet<String>> = HashMap::new();
    let mut trip_groups: HashMap<TripGroup, GroupedTrips> = HashMap::new();

    for trip in 0..st.trips.len() as u32 {
        if !st.trip_valid[trip as usize] {
            continue;
        }
        let Some(network_ref) = network_of(trip) else {
            continue;
        };
        let ongoing = is_ongoing(trip);
        let route = st.route_of(st.trip(trip));
        let mode = mode_of(route.route_type);
        let line_ref = ongoing.then(|| source.line_ref_of(&network_ref, &route.id));
        let start = st.stop_time_start(trip);
        for index in start..start + st.stop_time_count(trip) {
            let stop = st.store.stop_index(index, trip);
            stop_modes.entry(stop).and_modify(|current| *current = heaviest(current, mode)).or_insert(mode);
            let refs = stop_line_refs.entry(stop).or_default();
            if let Some(line_ref) = &line_ref {
                refs.insert(line_ref.clone());
            }
        }
        if ongoing {
            let record = st.trip(trip);
            let group = TripGroup {
                pattern: st.store.trip_pattern[trip as usize],
                route: record.route,
                direction: record.direction,
                headsign: record.headsign.clone(),
                network_ref,
            };
            trip_groups.entry(group).or_insert(GroupedTrips { sample: trip, count: 0 }).count += 1;
        }
    }
    let mut stop_destinations = count_destinations(source, st, &trip_groups, updated_at_ms);

    let mut departing: HashSet<String> = HashSet::new();
    let mut arriving: HashSet<String> = HashSet::new();
    for area in st.stop_areas.values() {
        let Some((start, end)) = st.stop_index.range_of(&area.id) else {
            continue;
        };
        for position in start..end {
            let stop_time = st.stop_index.stop_time_at(position);
            let trip = st.store.trip_of(stop_time);
            if !st.trip_valid[trip as usize] {
                continue;
            }
            let Some(network_ref) = network_of(trip) else {
                continue;
            };
            let ongoing = is_ongoing(trip);
            let route = st.route_of(st.trip(trip));
            let mode = mode_of(route.route_type);
            let service = services.entry(area.id.to_string()).or_insert_with(|| AreaService {
                course_count_by_network: IndexMap::new(),
                line_refs: BTreeSet::new(),
                mode,
            });
            *service.course_count_by_network.entry(network_ref.clone()).or_default() += 1;
            if ongoing {
                service.line_refs.insert(source.line_ref_of(&network_ref, &route.id));
            }
            service.mode = heaviest(service.mode, mode);

            let last = st.stop_time_start(trip) + st.stop_time_count(trip) - 1;
            if stop_time != last && st.store.flags(stop_time, trip) & NO_PICKUP == 0 {
                departing.insert(area.id.to_string());
            }
            if source.options.stop_arrivals {
                arriving.insert(area.id.to_string());
            }
        }
    }

    let temporary_stops: HashSet<u32> =
        served_calls.iter().map(|call| call.stop).filter(|stop| !stop_destinations.contains_key(stop)).collect();
    for call in served_calls {
        let Some(network_ref) = &call.network_ref else {
            continue;
        };
        let area_id = &call.area;
        let route = &st.routes[call.route as usize];
        let mode = mode_of(route.route_type);
        let service = services.entry(area_id.to_string()).or_insert_with(|| AreaService {
            course_count_by_network: IndexMap::new(),
            line_refs: BTreeSet::new(),
            mode,
        });
        *service.course_count_by_network.entry(network_ref.clone()).or_default() += 1;
        if call.imminent {
            service.line_refs.insert(source.line_ref_of(network_ref, &route.id));
        }
        service.mode = heaviest(service.mode, mode);
        stop_modes.entry(call.stop).and_modify(|current| *current = heaviest(current, mode)).or_insert(mode);
        let refs = stop_line_refs.entry(call.stop).or_default();
        if call.imminent {
            refs.insert(source.line_ref_of(network_ref, &route.id));
        }
        if temporary_stops.contains(&call.stop) {
            let destinations = stop_destinations.entry(call.stop).or_default();
            if let (true, Some(destination)) = (call.imminent, &call.destination) {
                let line = destinations.entry(source.line_ref_of(network_ref, &route.id)).or_default();
                line.entry(destination.clone()).or_default()[usize::from(call.direction == 1)] += 1;
            }
        }
        departing.insert(area_id.to_string());
        if source.options.stop_arrivals {
            arriving.insert(area_id.to_string());
        }
    }

    let mut merged: IndexMap<&str, &StopArea> = st.stop_areas.iter().map(|(id, area)| (&**id, area)).collect();
    for (id, area) in realtime_areas {
        merged.insert(id, area);
    }
    let mut manifests = Vec::new();
    for area in merged.into_values() {
        let Some(service) = services.get(&*area.id) else {
            continue;
        };
        let arrivals = arriving.contains(&*area.id);
        if !arrivals && !departing.contains(&*area.id) {
            continue;
        }
        let mut network_refs: Vec<(&String, &usize)> = service.course_count_by_network.iter().collect();
        network_refs.sort_by(|(a, count_a), (b, count_b)| count_b.cmp(count_a).then_with(|| locale_compare(a, b)));
        let network_refs: Vec<String> = network_refs.into_iter().map(|(network, _)| network.clone()).collect();
        let network_ref = network_refs[0].clone();

        let mut stop_refs: IndexMap<String, ()> = IndexMap::new();
        for network in &network_refs {
            for &stop in &area.stops {
                stop_refs.insert(source.stop_ref_of(network, &st.stop(stop).id), ());
            }
        }
        let publish_all =
            source.options.publish_unserved_platforms.as_ref().is_some_and(|predicate| predicate(st, area));
        let published_stops: Vec<u32> =
            area.stops.iter().copied().filter(|stop| publish_all || stop_modes.contains_key(stop)).collect();

        manifests.push(StopAreaManifest {
            reference: stop_area_ref(&network_ref, &area.id),
            name: area.name.to_string(),
            code: area.code.as_deref().map(str::to_owned),
            latitude: area.latitude,
            longitude: area.longitude,
            stop_points: build_stop_points(
                source,
                st,
                area,
                &network_ref,
                &published_stops,
                &stop_modes,
                service.mode,
                &stop_line_refs,
                &stop_destinations,
                &temporary_stops,
            ),
            network_ref,
            network_refs,
            stop_refs: stop_refs.into_keys().collect(),
            provider_id: provider_id.to_owned(),
            source_id: source.id.to_owned(),
            line_refs: service.line_refs.iter().cloned().collect(),
            mode: service.mode,
            arrivals: arrivals.then_some(true),
            updated_at: updated_at.clone(),
        });
    }
    manifests
}

fn is_indexable(manifest: &StopAreaManifest) -> bool {
    manifest.latitude.abs() <= 85.05
        && manifest.longitude.abs() <= 180.0
        && (manifest.latitude != 0.0 || manifest.longitude != 0.0)
}

#[derive(Default)]
pub struct StopAreaPublisher {
    fingerprint: String,
    published_at_ms: i64,
}

impl StopAreaPublisher {
    pub async fn refresh(
        &mut self,
        redis: &mut ConnectionManager,
        provider_id: &str,
        source: &Source,
        fingerprint: String,
    ) {
        if fingerprint != self.fingerprint || now_ms() - self.published_at_ms > REFRESH_MS {
            self.publish(redis, provider_id, source).await;
        }
    }

    pub async fn publish(&mut self, redis: &mut ConnectionManager, provider_id: &str, source: &Source) {
        match try_publish(redis, provider_id, source).await {
            Ok(fingerprint) => self.fingerprint = fingerprint,
            Err(error) => source.log.error("Failed to publish stop areas", Some(&error)),
        }
        self.published_at_ms = now_ms();
    }
}

async fn try_publish(redis: &mut ConnectionManager, provider_id: &str, source: &Source) -> anyhow::Result<String> {
    let now = now_ms();
    let (st, served, realtime_areas) = {
        let mut state = source.state.lock().unwrap();
        let Some(st) = state.gtfs.as_ref().map(|gtfs| gtfs.st.clone()) else {
            return Ok(String::new());
        };
        let served = realtime_served_calls(source, &mut state, now);
        (st, served, state.realtime_stop_areas.clone())
    };
    let manifests: Vec<StopAreaManifest> = build_manifests(source, &st, &realtime_areas, &served, provider_id, now)
        .into_iter()
        .filter(is_indexable)
        .collect();
    let areas_key = format!("stop-areas:source:{provider_id}:{}", source.id);
    let points_key = format!("stop-points:source:{provider_id}:{}", source.id);

    let current_refs: HashSet<&str> = manifests.iter().map(|manifest| manifest.reference.as_str()).collect();
    let current_stop_refs: HashSet<&str> =
        manifests.iter().flat_map(|manifest| manifest.stop_refs.iter().map(String::as_str)).collect();
    let previous_refs: Vec<String> = redis::cmd("SMEMBERS").arg(&areas_key).query_async(redis).await?;
    let previous_stop_refs: Vec<String> = redis::cmd("SMEMBERS").arg(&points_key).query_async(redis).await?;
    let stale_refs: Vec<&String> =
        previous_refs.iter().filter(|reference| !current_refs.contains(reference.as_str())).collect();
    let stale_stop_refs: Vec<&String> =
        previous_stop_refs.iter().filter(|reference| !current_stop_refs.contains(reference.as_str())).collect();

    if !stale_refs.is_empty() || !stale_stop_refs.is_empty() {
        let mut pipe = redis::pipe();
        pipe.atomic();
        if !stale_refs.is_empty() {
            pipe.cmd("ZREM").arg(STOP_AREAS_GEO_KEY).arg(&stale_refs).ignore();
        }
        let keys: Vec<String> = stale_refs
            .iter()
            .map(|reference| format!("{reference}:StopAreaManifest"))
            .chain(stale_stop_refs.iter().map(|reference| format!("{reference}:StopArea")))
            .collect();
        pipe.cmd("DEL").arg(keys).ignore();
        pipe.query_async::<()>(redis).await?;
    }

    for chunk in manifests.chunks(CHUNK_SIZE) {
        let mut pipe = redis::pipe();
        pipe.atomic();
        for manifest in chunk {
            pipe.cmd("SET")
                .arg(format!("{}:StopAreaManifest", manifest.reference))
                .arg(to_json(manifest))
                .arg("EX")
                .arg(STOP_AREA_TTL_SECONDS)
                .ignore();
            for stop_ref in &manifest.stop_refs {
                pipe.cmd("SET")
                    .arg(format!("{stop_ref}:StopArea"))
                    .arg(&manifest.reference)
                    .arg("EX")
                    .arg(STOP_AREA_TTL_SECONDS)
                    .ignore();
            }
        }
        let mut geoadd = redis::cmd("GEOADD");
        geoadd.arg(STOP_AREAS_GEO_KEY);
        for manifest in chunk {
            geoadd.arg(manifest.longitude).arg(manifest.latitude).arg(&manifest.reference);
        }
        pipe.add_command(geoadd).ignore();
        pipe.query_async::<()>(redis).await?;
    }

    let mut pipe = redis::pipe();
    pipe.atomic();
    pipe.cmd("DEL").arg(&[&areas_key, &points_key]).ignore();
    if !current_refs.is_empty() {
        pipe.cmd("SADD").arg(&areas_key).arg(current_refs.iter().collect::<Vec<_>>()).ignore();
        pipe.cmd("EXPIRE").arg(&areas_key).arg(STOP_AREA_TTL_SECONDS).ignore();
    }
    if !current_stop_refs.is_empty() {
        pipe.cmd("SADD").arg(&points_key).arg(current_stop_refs.iter().collect::<Vec<_>>()).ignore();
        pipe.cmd("EXPIRE").arg(&points_key).arg(STOP_AREA_TTL_SECONDS).ignore();
    }
    pipe.query_async::<()>(redis).await?;

    let invalidation = to_json(&serde_json::json!({ "providerId": provider_id, "sourceId": source.id }));
    redis::cmd("PUBLISH").arg("stop-areas:invalidated").arg(invalidation).query_async::<()>(redis).await?;

    source.log.info(&format!(
        "Published {} stop areas ({} areas and {} stop points removed)",
        manifests.len(),
        stale_refs.len(),
        stale_stop_refs.len()
    ));
    source.state.lock().unwrap().stop_area_refs = manifests.into_iter().map(|manifest| manifest.reference).collect();
    Ok(fingerprint(&st, &realtime_areas, &served))
}
