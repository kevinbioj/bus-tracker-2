use std::sync::{Arc, OnceLock};

use crate::util::geo::{direction, distance};
use crate::util::js::{js_round, number_to_string};

const STOP_LOCATION_TOLERANCE_M: f64 = 50.0;
const STOP_PASS_TOLERANCE_M: f64 = 10.0;

pub struct Shape {
    pub id: Arc<str>,
    points: Vec<f64>,
    pub recalculated_distances: bool,
    pub approximate_coordinates: bool,
    units_per_meter: OnceLock<f64>,
}

#[derive(Clone, Copy)]
pub struct ShapePoint {
    pub latitude: f64,
    pub longitude: f64,
    pub bearing: f64,
}

#[derive(Clone, Copy)]
pub struct Projection {
    pub latitude: f64,
    pub longitude: f64,
    pub distance: f64,
    pub bearing: Option<f64>,
    pub distance_traveled: Option<f64>,
}

#[derive(Clone, Copy)]
pub struct LocatedStop {
    pub latitude: f64,
    pub longitude: f64,
    pub bearing: Option<f64>,
    pub distance_traveled: Option<f64>,
}

impl Shape {
    pub fn new(id: Arc<str>, points: Vec<f64>, recalculated_distances: bool) -> Shape {
        Shape { id, points, recalculated_distances, approximate_coordinates: false, units_per_meter: OnceLock::new() }
    }

    pub fn from_polyline(id: &str, encoded: &str) -> Option<Shape> {
        let decoded = crate::util::polyline::decode_polyline(encoded, 1e5);
        if decoded.len() < 2 {
            return None;
        }
        let mut points = Vec::with_capacity(decoded.len() * 3);
        let mut traveled = 0.0;
        for (i, &(latitude, longitude)) in decoded.iter().enumerate() {
            if i > 0 {
                let (previous_latitude, previous_longitude) = decoded[i - 1];
                traveled += distance(previous_latitude, previous_longitude, latitude, longitude);
            }
            points.extend_from_slice(&[latitude, longitude, traveled]);
        }
        let mut shape = Shape::new(Arc::from(id), points, true);
        shape.approximate_coordinates = true;
        Some(shape)
    }

    pub fn from_points(id: Arc<str>, points: &[(f64, f64)]) -> Shape {
        let mut values = Vec::with_capacity(points.len() * 3);
        let mut traveled = 0.0;
        for (i, &(latitude, longitude)) in points.iter().enumerate() {
            if i > 0 {
                traveled += distance(points[i - 1].0, points[i - 1].1, latitude, longitude);
            }
            values.extend_from_slice(&[latitude, longitude, traveled]);
        }
        Shape::new(id, values, true)
    }

    pub fn project_stops_in_order(&self, stops: &[(f64, f64)]) -> Vec<f64> {
        let first_or_zero = || {
            let value = self.dist(0).unwrap_or(f64::NAN);
            if value == 0.0 || value.is_nan() { 0.0 } else { value }
        };
        if self.len() < 2 {
            return stops.iter().map(|_| first_or_zero()).collect();
        }
        if (0..self.len()).any(|i| self.dist(i).is_none_or(f64::is_nan)) {
            return stops.iter().map(|&(lat, lon)| self.find_closest_point_distance(lat, lon)).collect();
        }
        let segments = self.len() - 1;
        let mut offsets = vec![0f64; segments];
        let mut alongs = vec![0f64; segments];
        let mut distances = Vec::with_capacity(stops.len());
        let mut min_distance = f64::NEG_INFINITY;
        for (k, &(latitude, longitude)) in stops.iter().enumerate() {
            let meters_per_degree_latitude = 111_320.0;
            let meters_per_degree_longitude =
                meters_per_degree_latitude * libm::cos(latitude * std::f64::consts::PI / 180.0);
            let mut best_offset = f64::INFINITY;
            let mut best_segment: Option<usize> = None;
            for j in 0..segments {
                let a_distance = self.dist(j).unwrap();
                let b_distance = self.dist(j + 1).unwrap();
                offsets[j] = f64::INFINITY;
                if b_distance < min_distance {
                    continue;
                }
                let ax = (self.lon(j) - longitude) * meters_per_degree_longitude;
                let ay = (self.lat(j) - latitude) * meters_per_degree_latitude;
                let dx = (self.lon(j + 1) - self.lon(j)) * meters_per_degree_longitude;
                let dy = (self.lat(j + 1) - self.lat(j)) * meters_per_degree_latitude;
                let length_squared = dx * dx + dy * dy;
                let mut t =
                    if length_squared == 0.0 { 0.0 } else { (-(ax * dx + ay * dy) / length_squared).min(1.0).max(0.0) };
                if a_distance < min_distance && b_distance > a_distance {
                    t = t.max((min_distance - a_distance) / (b_distance - a_distance));
                }
                offsets[j] = (ax + t * dx).hypot(ay + t * dy);
                alongs[j] = a_distance + t * (b_distance - a_distance);
                if offsets[j] < best_offset {
                    best_offset = offsets[j];
                    best_segment = Some(j);
                }
            }
            let Some(best_segment) = best_segment else {
                distances.push(min_distance.max(self.dist(self.len() - 1).unwrap()));
                continue;
            };
            let mut chosen = best_segment;
            let is_first = k == 0;
            let is_last = k == stops.len() - 1;
            if is_first != is_last {
                let threshold = best_offset + STOP_PASS_TOLERANCE_M;
                let mut passes: Vec<(usize, usize)> = Vec::new();
                for (j, &offset) in offsets.iter().enumerate() {
                    if offset > threshold {
                        continue;
                    }
                    match passes.last_mut() {
                        Some(pass) if pass.1 + 1 == j => pass.1 = j,
                        _ => passes.push((j, j)),
                    }
                }
                let pass = if is_first { passes[0] } else { *passes.last().unwrap() };
                chosen = pass.0;
                for j in pass.0..=pass.1 {
                    if offsets[j] < offsets[chosen] {
                        chosen = j;
                    }
                }
            }
            min_distance = alongs[chosen];
            distances.push(min_distance);
        }
        distances
    }

    pub fn distance_to_position(&self, latitude: f64, longitude: f64) -> f64 {
        self.project_position(latitude, longitude).map(|projection| projection.distance).unwrap_or(f64::INFINITY)
    }

    pub fn slice_between_positions(&self, from: (f64, f64), to: (f64, f64)) -> Vec<(f64, f64)> {
        let from_index = self.find_closest_point_index(from.0, from.1);
        let to_index = self.find_closest_point_index(to.0, to.1);
        if to_index <= from_index {
            return Vec::new();
        }
        (from_index..=to_index).map(|i| (self.lat(i), self.lon(i))).collect()
    }

    pub fn slice_between_distances(&self, from: f64, to: f64, id: Arc<str>) -> Option<Shape> {
        let mut from_index = 0;
        while from_index + 1 < self.len() && self.dist(from_index).unwrap_or(0.0) < from {
            from_index += 1;
        }
        let mut to_index = self.len().saturating_sub(1);
        while to_index > from_index && self.dist(to_index).unwrap_or(0.0) > to {
            to_index -= 1;
        }
        if (from_index == 0 && to_index + 1 == self.len()) || to_index < from_index + 1 {
            return None;
        }
        let mut shape =
            Shape::new(id, self.points[from_index * 3..(to_index + 1) * 3].to_vec(), self.recalculated_distances);
        shape.approximate_coordinates = self.approximate_coordinates;
        Some(shape)
    }

    pub fn len(&self) -> usize {
        self.points.len() / 3
    }

    pub fn lat(&self, index: usize) -> f64 {
        self.points[index * 3]
    }

    pub fn lon(&self, index: usize) -> f64 {
        self.points[index * 3 + 1]
    }

    pub fn dist(&self, index: usize) -> Option<f64> {
        self.points.get(index * 3 + 2).copied()
    }

    pub fn units_per_meter(&self) -> f64 {
        *self.units_per_meter.get_or_init(|| {
            let mut meters = 0.0;
            for i in 1..self.len() {
                meters += distance(self.lat(i - 1), self.lon(i - 1), self.lat(i), self.lon(i));
            }
            let last = if self.len() == 0 { None } else { self.dist(self.len() - 1) };
            let units = last.unwrap_or(0.0) - self.dist(0).unwrap_or(0.0);
            let ratio = units / meters;
            if self.recalculated_distances || !ratio.is_finite() || ratio <= 0.0 { 1.0 } else { ratio }
        })
    }

    pub fn find_closest_point_index(&self, lat: f64, lon: f64) -> usize {
        let cos_lat = libm::cos(lat * std::f64::consts::PI / 180.0);
        let mut closest = f64::INFINITY;
        let mut closest_index = 0;
        for i in 0..self.len() {
            let dx = (self.lon(i) - lon) * cos_lat;
            let dy = self.lat(i) - lat;
            let d = dx * dx + dy * dy;
            if d < closest {
                closest = d;
                closest_index = i;
            }
        }
        closest_index
    }

    pub fn find_closest_point_distance(&self, lat: f64, lon: f64) -> f64 {
        let value = self.dist(self.find_closest_point_index(lat, lon)).unwrap_or(0.0);
        if value == 0.0 || value.is_nan() { 0.0 } else { value }
    }

    pub fn find_point_index(&self, distance_traveled: f64) -> Option<usize> {
        let mut low: i64 = 0;
        let mut high: i64 = self.len() as i64 - 1;
        while low <= high {
            let mid = ((low + high) as u64 >> 1) as i64;
            let mid_dist = self.dist(mid as usize)?;
            if mid_dist.is_nan() {
                return None;
            }
            if mid_dist < distance_traveled {
                low = mid + 1;
            } else if mid_dist > distance_traveled {
                high = mid - 1;
            } else {
                return Some(mid as usize);
            }
        }
        Some(high.max(0) as usize)
    }

    pub fn interpolate_at(&self, distance_traveled: f64) -> Option<ShapePoint> {
        let point_index = self.find_point_index(distance_traveled)?;
        let next_point_index = (point_index + 1).min(self.len().saturating_sub(1));
        let current_distance = self.dist(point_index)?;
        let next_distance = self.dist(next_point_index)?;
        if current_distance.is_nan() || next_distance.is_nan() {
            return None;
        }
        let current_latitude = self.lat(point_index);
        let current_longitude = self.lon(point_index);
        let next_latitude = self.lat(next_point_index);
        let next_longitude = self.lon(next_point_index);
        let ratio = if next_distance == current_distance {
            0.0
        } else {
            (distance_traveled - current_distance) / (next_distance - current_distance)
        };
        let bearing_from = if next_point_index == point_index { point_index.saturating_sub(1) } else { point_index };
        Some(ShapePoint {
            latitude: current_latitude + (next_latitude - current_latitude) * ratio,
            longitude: current_longitude + (next_longitude - current_longitude) * ratio,
            bearing: direction(self.lon(bearing_from), self.lat(bearing_from), next_longitude, next_latitude),
        })
    }

    pub fn locate_stop(&self, latitude: f64, longitude: f64, distance_traveled: Option<f64>) -> Option<LocatedStop> {
        if let Some(distance_traveled) = distance_traveled
            && let Some(point) = self.interpolate_at(distance_traveled)
            && distance(latitude, longitude, point.latitude, point.longitude) <= STOP_LOCATION_TOLERANCE_M
        {
            return Some(LocatedStop {
                latitude: point.latitude,
                longitude: point.longitude,
                bearing: Some(point.bearing),
                distance_traveled: Some(distance_traveled),
            });
        }
        let projection = self.project_position(latitude, longitude)?;
        Some(LocatedStop {
            latitude: projection.latitude,
            longitude: projection.longitude,
            bearing: projection.bearing,
            distance_traveled: projection.distance_traveled,
        })
    }

    pub fn project_position(&self, latitude: f64, longitude: f64) -> Option<Projection> {
        if self.len() == 0 {
            return None;
        }
        if self.len() == 1 {
            return Some(Projection {
                latitude: self.lat(0),
                longitude: self.lon(0),
                distance: distance(latitude, longitude, self.lat(0), self.lon(0)),
                bearing: None,
                distance_traveled: self.dist(0),
            });
        }

        let cos_lat = libm::cos(latitude * std::f64::consts::PI / 180.0);
        let px = longitude * cos_lat;
        let py = latitude;
        let mut closest_offset_squared = f64::INFINITY;
        let mut closest_latitude = latitude;
        let mut closest_longitude = longitude;
        let mut closest_segment = 0;
        let mut closest_ratio = 0.0;

        for i in 0..self.len() - 1 {
            let a_lat = self.lat(i);
            let a_lon = self.lon(i);
            let b_lat = self.lat(i + 1);
            let b_lon = self.lon(i + 1);
            let ax = a_lon * cos_lat;
            let ay = a_lat;
            let dx = b_lon * cos_lat - ax;
            let dy = b_lat - ay;
            let length_squared = dx * dx + dy * dy;
            let mut t = if length_squared == 0.0 { 0.0 } else { ((px - ax) * dx + (py - ay) * dy) / length_squared };
            t = t.min(1.0).max(0.0);
            let offset_x = px - (ax + t * dx);
            let offset_y = py - (ay + t * dy);
            let offset_squared = offset_x * offset_x + offset_y * offset_y;
            if offset_squared < closest_offset_squared {
                closest_offset_squared = offset_squared;
                closest_latitude = a_lat + t * (b_lat - a_lat);
                closest_longitude = a_lon + t * (b_lon - a_lon);
                closest_segment = i;
                closest_ratio = t;
            }
        }

        let from = self.dist(closest_segment);
        let to = self.dist(closest_segment + 1);
        Some(Projection {
            latitude: closest_latitude,
            longitude: closest_longitude,
            distance: distance(latitude, longitude, closest_latitude, closest_longitude),
            bearing: Some(direction(
                self.lon(closest_segment),
                self.lat(closest_segment),
                self.lon(closest_segment + 1),
                self.lat(closest_segment + 1),
            )),
            distance_traveled: match (from, to) {
                (Some(from), Some(to)) if !(from + to).is_nan() => Some(from + closest_ratio * (to - from)),
                _ => None,
            },
        })
    }

    pub fn points(&self) -> impl Iterator<Item = (f64, f64)> + '_ {
        (0..self.len()).map(|i| (self.lat(i), self.lon(i)))
    }

    pub fn to_path_json(&self) -> String {
        let number = |value: f64| if value.is_finite() { number_to_string(value) } else { "null".to_owned() };
        let mut out = String::with_capacity(self.len() * 32 + 8);
        out.push_str("{\"p\":[");
        for i in 0..self.len() {
            if i > 0 {
                out.push(',');
            }
            let latitude = js_round(self.lat(i) * 1_000_000.0) / 1_000_000.0;
            let longitude = js_round(self.lon(i) * 1_000_000.0) / 1_000_000.0;
            let distance = match self.dist(i) {
                Some(d) if d != 0.0 && !d.is_nan() => number(js_round(d * 10.0) / 10.0),
                _ => "null".to_owned(),
            };
            out.push('[');
            out.push_str(&number(latitude));
            out.push(',');
            out.push_str(&number(longitude));
            out.push(',');
            out.push_str(&distance);
            out.push(']');
        }
        out.push_str("]}");
        out
    }
}
