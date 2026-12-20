use std::sync::{Arc, Mutex, Weak};

use super::shape::Shape;
use crate::util::geo::distance;

const MATCH_TOLERANCE_M: f64 = 2.0;
const MAX_DETOUR_RATIO: f64 = 1.5;
const MAX_DETOUR_SLACK_M: f64 = 20.0;

#[derive(Clone, Copy)]
struct Projection {
    segment: usize,
    t: f64,
    latitude: f64,
    longitude: f64,
}

type CacheEntry = (Weak<Shape>, Weak<Shape>, Arc<Shape>);

pub fn restore_shape_precision(degraded: &Arc<Shape>, reference: &Arc<Shape>) -> Arc<Shape> {
    static CACHE: Mutex<Vec<CacheEntry>> = Mutex::new(Vec::new());
    {
        let mut cache = CACHE.lock().unwrap();
        cache.retain(|(a, b, _)| a.strong_count() > 0 && b.strong_count() > 0);
        if let Some((_, _, restored)) = cache.iter().find(|(a, b, _)| {
            std::ptr::eq(a.as_ptr(), Arc::as_ptr(degraded)) && std::ptr::eq(b.as_ptr(), Arc::as_ptr(reference))
        }) {
            return restored.clone();
        }
    }
    let restored = compute(degraded, reference).unwrap_or_else(|| degraded.clone());
    CACHE.lock().unwrap().push((Arc::downgrade(degraded), Arc::downgrade(reference), restored.clone()));
    restored
}

fn compute(degraded: &Arc<Shape>, reference: &Shape) -> Option<Arc<Shape>> {
    if degraded.len() < 2 || reference.len() < 2 {
        return None;
    }
    let mut reference_distances = vec![0f64; reference.len()];
    for i in 1..reference.len() {
        reference_distances[i] = reference_distances[i - 1]
            + distance(reference.lat(i - 1), reference.lon(i - 1), reference.lat(i), reference.lon(i));
    }
    let along = |projection: &Projection| {
        reference_distances[projection.segment]
            + projection.t * (reference_distances[projection.segment + 1] - reference_distances[projection.segment])
    };

    let count = degraded.len();
    let mut projections: Vec<Option<Projection>> = Vec::with_capacity(count);
    let mut last: Option<Projection> = None;
    for i in 0..count {
        let projection = project_on_reference(reference, degraded.lat(i), degraded.lon(i), last);
        projections.push(projection);
        last = projection.or(last);
    }

    let linked_to_previous = |i: usize| {
        if i == 0 || i >= count {
            return false;
        }
        let (Some(previous), Some(current)) = (projections[i - 1], projections[i]) else {
            return false;
        };
        let chord = distance(degraded.lat(i - 1), degraded.lon(i - 1), degraded.lat(i), degraded.lon(i));
        along(&current) - along(&previous) <= chord * MAX_DETOUR_RATIO + MAX_DETOUR_SLACK_M
    };

    let mut points: Vec<(f64, f64)> = Vec::new();
    let mut push = |latitude: f64, longitude: f64| {
        if points.last() != Some(&(latitude, longitude)) {
            points.push((latitude, longitude));
        }
    };
    let mut matched = 0;
    for i in 0..count {
        let Some(projection) = projections[i] else {
            push(degraded.lat(i), degraded.lon(i));
            continue;
        };
        matched += 1;
        let linked = linked_to_previous(i);
        if linked {
            let previous = projections[i - 1].unwrap();
            for vertex in previous.segment + 1..=projection.segment {
                push(reference.lat(vertex), reference.lon(vertex));
            }
        }
        if !linked || !linked_to_previous(i + 1) {
            push(projection.latitude, projection.longitude);
        }
    }
    if matched == 0 {
        return None;
    }
    Some(Arc::new(Shape::from_points(Arc::from(format!("{}~{}", degraded.id, reference.id)), &points)))
}

fn project_on_reference(
    reference: &Shape,
    latitude: f64,
    longitude: f64,
    previous: Option<Projection>,
) -> Option<Projection> {
    let meters_per_degree_latitude = 111_320.0;
    let meters_per_degree_longitude = meters_per_degree_latitude * libm::cos(latitude * std::f64::consts::PI / 180.0);
    let mut best: Option<(usize, f64, f64)> = None;
    let start = previous.map(|previous| previous.segment).unwrap_or(0);
    for segment in start..reference.len().saturating_sub(1) {
        let (a_lat, a_lon) = (reference.lat(segment), reference.lon(segment));
        let (b_lat, b_lon) = (reference.lat(segment + 1), reference.lon(segment + 1));
        let ax = (a_lon - longitude) * meters_per_degree_longitude;
        let ay = (a_lat - latitude) * meters_per_degree_latitude;
        let dx = (b_lon - a_lon) * meters_per_degree_longitude;
        let dy = (b_lat - a_lat) * meters_per_degree_latitude;
        let length_squared = dx * dx + dy * dy;
        let mut t = if length_squared == 0.0 { 0.0 } else { (-(ax * dx + ay * dy) / length_squared).min(1.0).max(0.0) };
        if let Some(previous) = previous {
            if segment == previous.segment {
                t = t.max(previous.t);
            }
        }
        let offset = (ax + t * dx).hypot(ay + t * dy);
        if offset <= MATCH_TOLERANCE_M {
            if best.is_none_or(|(_, _, best_offset)| offset < best_offset) {
                best = Some((segment, t, offset));
            }
        } else if best.is_some() {
            break;
        }
    }
    let (segment, t, _) = best?;
    let (a_lat, a_lon) = (reference.lat(segment), reference.lon(segment));
    let (b_lat, b_lon) = (reference.lat(segment + 1), reference.lon(segment + 1));
    let distance_to_a = distance(latitude, longitude, a_lat, a_lon);
    let distance_to_b = distance(latitude, longitude, b_lat, b_lon);
    let can_snap_to_a = previous.is_none_or(|previous| segment > previous.segment || previous.t == 0.0);
    if can_snap_to_a && distance_to_a <= MATCH_TOLERANCE_M && distance_to_a <= distance_to_b {
        return Some(Projection { segment, t: 0.0, latitude: a_lat, longitude: a_lon });
    }
    if distance_to_b <= MATCH_TOLERANCE_M {
        if segment + 1 < reference.len() - 1 {
            return Some(Projection { segment: segment + 1, t: 0.0, latitude: b_lat, longitude: b_lon });
        }
        return Some(Projection { segment, t: 1.0, latitude: b_lat, longitude: b_lon });
    }
    Some(Projection { segment, t, latitude: a_lat + t * (b_lat - a_lat), longitude: a_lon + t * (b_lon - a_lon) })
}
