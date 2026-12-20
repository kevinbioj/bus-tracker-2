use crate::model::gtfs::StaticGtfs;
use crate::model::journey::{Call, compute_calls_for_date};
use crate::model::rt::TripUpdate;
use crate::util::date::Day;
use crate::util::time::epoch_ms_from_secs;

pub const MAX_STOP_TIME_DELTA_SECONDS: i64 = 15 * 60;
const MIN_MATCHED_STOPS: usize = 2;
const MIN_MATCHED_STOP_RATIO: f64 = 0.6;

pub struct Candidate {
    pub date: Day,
    pub trip: u32,
    pub calls: Vec<Call>,
}

pub struct Match<'a> {
    pub candidate: &'a Candidate,
    pub calls: Vec<Call>,
}

struct Pair {
    added_index: usize,
    static_index: usize,
    matched_stops: usize,
    total_delta_ms: i64,
    previous: Option<usize>,
}

fn call_time_ms(call: &Call) -> i64 {
    call.expected_arrival.unwrap_or(call.aimed_arrival)
}

struct Score {
    matched: Vec<Option<usize>>,
    matched_stops: usize,
    total_delta_ms: i64,
}

fn score_candidate(st: &StaticGtfs, added: &[Call], candidate: &Candidate, max_delta_ms: i64) -> Score {
    let mut pairs: Vec<Pair> = Vec::new();
    for (added_index, added_call) in added.iter().enumerate() {
        let added_time = call_time_ms(added_call);
        let added_stop = &st.stop(added_call.stop).id;
        for (static_index, static_call) in candidate.calls.iter().enumerate() {
            if &st.stop(static_call.stop).id != added_stop {
                continue;
            }
            let delta = (call_time_ms(static_call) - added_time).abs();
            if delta > max_delta_ms {
                continue;
            }
            let mut previous = None;
            let mut matched_stops = 1;
            let mut total_delta_ms = delta;
            for (previous_index, pair) in pairs.iter().enumerate() {
                if pair.added_index >= added_index || pair.static_index >= static_index {
                    continue;
                }
                let candidate_matched = pair.matched_stops + 1;
                let candidate_total = pair.total_delta_ms + delta;
                if candidate_matched > matched_stops
                    || (candidate_matched == matched_stops && candidate_total < total_delta_ms)
                {
                    previous = Some(previous_index);
                    matched_stops = candidate_matched;
                    total_delta_ms = candidate_total;
                }
            }
            pairs.push(Pair { added_index, static_index, matched_stops, total_delta_ms, previous });
        }
    }
    let mut best: Option<usize> = None;
    for (index, pair) in pairs.iter().enumerate() {
        let better = match best {
            None => true,
            Some(best) => {
                pair.matched_stops > pairs[best].matched_stops
                    || (pair.matched_stops == pairs[best].matched_stops
                        && pair.total_delta_ms < pairs[best].total_delta_ms)
            }
        };
        if better {
            best = Some(index);
        }
    }
    let mut matched = vec![None; added.len()];
    let mut cursor = best;
    while let Some(index) = cursor {
        let pair = &pairs[index];
        matched[pair.added_index] = Some(pair.static_index);
        cursor = pair.previous;
    }
    Score {
        matched,
        matched_stops: best.map(|best| pairs[best].matched_stops).unwrap_or(0),
        total_delta_ms: best.map(|best| pairs[best].total_delta_ms).unwrap_or(0),
    }
}

pub fn find_match<'a>(
    st: &StaticGtfs,
    trip_update: &TripUpdate,
    added: &[Call],
    start_date: Day,
    candidates: &'a [Candidate],
) -> Option<Match<'a>> {
    let route_id = trip_update.trip.route_id.as_deref()?;
    let max_delta_ms = MAX_STOP_TIME_DELTA_SECONDS * 1000;
    let mut best: Option<(&Candidate, Score)> = None;
    for candidate in candidates {
        if candidate.date != start_date {
            continue;
        }
        let trip = st.trip(candidate.trip);
        if &*st.route_of(trip).id != route_id || trip.shape.is_none() {
            continue;
        }
        let score = score_candidate(st, added, candidate, max_delta_ms);
        if score.matched_stops != added.len() {
            continue;
        }
        if score.matched_stops < MIN_MATCHED_STOPS.min(added.len()) {
            continue;
        }
        if (score.matched_stops as f64) / (added.len() as f64) < MIN_MATCHED_STOP_RATIO {
            continue;
        }
        let better = match &best {
            None => true,
            Some((_, current)) => {
                score.matched_stops > current.matched_stops
                    || (score.matched_stops == current.matched_stops && score.total_delta_ms < current.total_delta_ms)
            }
        };
        if better {
            best = Some((candidate, score));
        }
    }
    let (candidate, score) = best?;
    let shape = st.shape_of(st.trip(candidate.trip)).unwrap();
    let calls = added
        .iter()
        .zip(&score.matched)
        .map(|(call, matched)| {
            let mut call = call.clone();
            let static_distance = matched.and_then(|index| candidate.calls[index].distance_traveled);
            call.distance_traveled = Some(static_distance.unwrap_or_else(|| {
                let stop = st.stop(call.stop);
                shape.find_closest_point_distance(stop.latitude, stop.longitude)
            }));
            call
        })
        .collect();
    Some(Match { candidate, calls })
}

pub fn scheduled_candidates(
    st: &StaticGtfs,
    trip_update: &TripUpdate,
    added: &[Call],
    start_date: Day,
) -> Vec<Candidate> {
    let Some(route_id) = trip_update.trip.route_id.as_deref() else {
        return Vec::new();
    };
    if added.is_empty() {
        return Vec::new();
    }
    let earliest = added.iter().map(call_time_ms).min().unwrap();
    let latest = added.iter().map(call_time_ms).max().unwrap();
    let tolerance = MAX_STOP_TIME_DELTA_SECONDS * 1000;
    let mut candidates = Vec::new();
    for &trip in st.trips_of_route(route_id) {
        let record = st.trip(trip);
        if record.shape.is_none() {
            continue;
        }
        let zone = st.time_zone_of(record);
        if epoch_ms_from_secs(start_date, st.first_arrival_secs(trip), zone) > earliest + tolerance {
            continue;
        }
        if epoch_ms_from_secs(start_date, st.last_arrival_secs(trip), zone) < latest - tolerance {
            continue;
        }
        if !st.service_of(record).runs_on(start_date) {
            continue;
        }
        candidates.push(Candidate { date: start_date, trip, calls: compute_calls_for_date(st, trip, start_date) });
    }
    candidates
}
