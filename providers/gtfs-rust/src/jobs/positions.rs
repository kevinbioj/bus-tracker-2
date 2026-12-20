use std::collections::{HashMap, HashSet};

use super::vehicle_journey::VehicleJourney;
use crate::util::geo::group_by_proximity;
use crate::util::js::utf16_fnv1a;
use crate::util::log::Logger;

const STOPPED_OVERLAP_THRESHOLD_METERS: f64 = 5.0;
const QUEUE_SPACING_METERS: f64 = 3.0;
const OVERLAP_THRESHOLD_METERS: f64 = 3.0;
const SCATTER_RADIUS_METERS: f64 = 6.0;
const SECTOR_COUNT: usize = 8;
const RING_STEP_METERS: f64 = 5.0;
const METERS_PER_DEGREE_LATITUDE: f64 = 111_320.0;
const MAX_CLUSTER_SIZE: usize = 64;

pub fn stack_stopped_positions(
    journeys: &mut [VehicleJourney],
    shapes: &HashMap<String, std::sync::Arc<crate::model::shape::Shape>>,
) -> usize {
    struct Candidate {
        index: usize,
        distance_traveled: f64,
        shape: std::sync::Arc<crate::model::shape::Shape>,
        arrived_at: f64,
    }
    let mut candidates: Vec<Candidate> = Vec::new();
    for (index, journey) in journeys.iter().enumerate() {
        let position = &journey.position;
        if position.kind != "COMPUTED" || !position.at_stop {
            continue;
        }
        let Some(distance_traveled) = position.distance_traveled.filter(|distance| distance.is_finite()) else {
            continue;
        };
        let Some(shape) = shapes.get(&journey.id).cloned() else {
            continue;
        };
        let arrived_at = position
            .recorded_at
            .parse::<jiff::Timestamp>()
            .map(|timestamp| timestamp.as_millisecond() as f64)
            .unwrap_or(f64::INFINITY);
        candidates.push(Candidate { index, distance_traveled, shape, arrived_at });
    }
    if candidates.len() < 2 {
        return 0;
    }

    let positions: Vec<(f64, f64)> = candidates
        .iter()
        .map(|candidate| (journeys[candidate.index].position.latitude, journeys[candidate.index].position.longitude))
        .collect();
    let mut stacked = 0;
    for mut queue in group_by_proximity(&positions, STOPPED_OVERLAP_THRESHOLD_METERS) {
        if queue.len() < 2 {
            continue;
        }
        queue.sort_by(|&a, &b| {
            let (a, b) = (&candidates[a], &candidates[b]);
            a.arrived_at
                .partial_cmp(&b.arrived_at)
                .unwrap_or(std::cmp::Ordering::Equal)
                .then_with(|| journeys[a.index].id.cmp(&journeys[b.index].id))
        });
        for (rank, &member) in queue.iter().enumerate().skip(1) {
            let candidate = &candidates[member];
            let shape = &candidate.shape;
            let distance_traveled =
                candidate.distance_traveled - rank as f64 * QUEUE_SPACING_METERS * shape.units_per_meter();
            let Some(point) = shape.interpolate_at(distance_traveled) else {
                continue;
            };
            let position = &mut journeys[candidate.index].position;
            position.latitude = point.latitude;
            position.longitude = point.longitude;
            position.bearing = Some(point.bearing);
            position.distance_traveled = Some(distance_traveled);
            stacked += 1;
        }
    }
    stacked
}

pub fn scatter_overlapping_positions(journeys: &mut [VehicleJourney], log: &Logger) -> usize {
    let candidates: Vec<usize> = journeys
        .iter()
        .enumerate()
        .filter(|(_, journey)| journey.position.kind == "GPS")
        .map(|(index, _)| index)
        .collect();
    if candidates.len() < 2 {
        return 0;
    }
    let positions: Vec<(f64, f64)> = candidates
        .iter()
        .map(|&index| (journeys[index].position.latitude, journeys[index].position.longitude))
        .collect();

    let mut scattered = 0;
    let mut oversized = 0;
    for cluster in group_by_proximity(&positions, OVERLAP_THRESHOLD_METERS) {
        if cluster.len() < 2 {
            continue;
        }
        if cluster.len() > MAX_CLUSTER_SIZE {
            oversized += cluster.len();
            continue;
        }
        let mut members: Vec<usize> = cluster.iter().map(|&member| candidates[member]).collect();
        members.sort_by(|&a, &b| journeys[a].id.cmp(&journeys[b].id));

        let mut taken: HashSet<usize> = HashSet::new();
        let mut first_open_ring = 0usize;
        for index in members {
            let preferred = utf16_fnv1a(&journeys[index].id) as usize % SECTOR_COUNT;
            let mut slot = first_open_ring * SECTOR_COUNT + preferred;
            let mut attempt = 1usize;
            while taken.contains(&slot) {
                slot = (first_open_ring + attempt / SECTOR_COUNT) * SECTOR_COUNT + (preferred + attempt) % SECTOR_COUNT;
                attempt += 1;
            }
            taken.insert(slot);
            while taken.len() >= (first_open_ring + 1) * SECTOR_COUNT {
                first_open_ring += 1;
            }
            let ring = slot / SECTOR_COUNT;
            let angle = (2.0 * std::f64::consts::PI * (slot % SECTOR_COUNT) as f64) / SECTOR_COUNT as f64;
            let radius = SCATTER_RADIUS_METERS + ring as f64 * RING_STEP_METERS;
            let position = &mut journeys[index].position;
            let latitude = position.latitude;
            let meters_per_degree_longitude =
                (METERS_PER_DEGREE_LATITUDE * libm::cos(latitude * std::f64::consts::PI / 180.0)).max(1.0);
            position.latitude = latitude + (radius * libm::sin(angle)) / METERS_PER_DEGREE_LATITUDE;
            position.longitude += (radius * libm::cos(angle)) / meters_per_degree_longitude;
            scattered += 1;
        }
    }
    if oversized > 0 {
        log.warn(
            &format!("{oversized} vehicles share a point with more than {MAX_CLUSTER_SIZE} others, left in place"),
            None,
        );
    }
    scattered
}
