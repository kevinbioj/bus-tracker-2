pub mod polyline;
pub mod shape;

pub const EARTH_RADIUS_M: f64 = 6_371_000.0;
pub const METERS_PER_DEGREE_LATITUDE: f64 = 111_320.0;

pub fn to_rad(deg: f64) -> f64 {
    deg * std::f64::consts::PI / 180.0
}

fn to_deg(rad: f64) -> f64 {
    rad * 180.0 / std::f64::consts::PI
}

pub fn distance(lat1: f64, lon1: f64, lat2: f64, lon2: f64) -> f64 {
    let phi1 = to_rad(lat1);
    let phi2 = to_rad(lat2);
    let delta_phi = to_rad(lat2 - lat1);
    let delta_lambda = to_rad(lon2 - lon1);
    let a = libm::sin(delta_phi / 2.0) * libm::sin(delta_phi / 2.0)
        + libm::cos(phi1) * libm::cos(phi2) * libm::sin(delta_lambda / 2.0) * libm::sin(delta_lambda / 2.0);
    let c = 2.0 * libm::atan2(a.sqrt(), (1.0 - a).sqrt());
    EARTH_RADIUS_M * c
}

pub fn direction(lon1: f64, lat1: f64, lon2: f64, lat2: f64) -> f64 {
    let phi1 = to_rad(lat1);
    let phi2 = to_rad(lat2);
    let delta_lambda = to_rad(lon2 - lon1);
    let x = libm::sin(delta_lambda) * libm::cos(phi2);
    let y = libm::cos(phi1) * libm::sin(phi2) - libm::sin(phi1) * libm::cos(phi2) * libm::cos(delta_lambda);
    let theta = libm::atan2(x, y);
    (to_deg(theta) + 360.0) % 360.0
}

pub fn meters_per_degree_longitude(latitude: f64) -> f64 {
    METERS_PER_DEGREE_LATITUDE * libm::cos(to_rad(latitude))
}

pub fn equirectangular_distance(a: (f64, f64), b: (f64, f64)) -> f64 {
    let mean_latitude = ((a.0 + b.0) / 2.0) * (std::f64::consts::PI / 180.0);
    let d_lat = (b.0 - a.0) * (std::f64::consts::PI / 180.0);
    let d_lon = (b.1 - a.1) * (std::f64::consts::PI / 180.0) * libm::cos(mean_latitude);
    d_lat.hypot(d_lon) * EARTH_RADIUS_M
}

pub fn is_valid_coordinates(latitude: f64, longitude: f64) -> bool {
    latitude.is_finite() && longitude.is_finite() && latitude.abs() <= 85.0 && longitude.abs() <= 180.0
}

#[derive(Clone)]
struct Cell {
    members: Vec<usize>,
    min_latitude: f64,
    max_latitude: f64,
    min_longitude: f64,
    max_longitude: f64,
}

pub fn group_by_proximity(positions: &[(f64, f64)], threshold_meters: f64) -> Vec<Vec<usize>> {
    let cell_meters = threshold_meters / 1.5;
    let reach = (threshold_meters / cell_meters).ceil() as i64;
    let row_of = |latitude: f64| ((latitude * METERS_PER_DEGREE_LATITUDE) / cell_meters).floor() as i64;
    let column_of = |longitude: f64, row: i64| {
        let row_latitude = ((row as f64 + 0.5) * cell_meters) / METERS_PER_DEGREE_LATITUDE;
        let meters_per_degree_longitude = meters_per_degree_longitude(row_latitude);
        ((longitude * meters_per_degree_longitude) / cell_meters).floor() as i64
    };

    let mut cells: indexmap::IndexMap<(i64, i64), Cell> = indexmap::IndexMap::new();
    for (index, &(latitude, longitude)) in positions.iter().enumerate() {
        if !is_valid_coordinates(latitude, longitude) {
            continue;
        }
        let row = row_of(latitude);
        let key = (row, column_of(longitude, row));
        match cells.get_mut(&key) {
            None => {
                cells.insert(
                    key,
                    Cell {
                        members: vec![index],
                        min_latitude: latitude,
                        max_latitude: latitude,
                        min_longitude: longitude,
                        max_longitude: longitude,
                    },
                );
            }
            Some(cell) => {
                cell.members.push(index);
                cell.min_latitude = cell.min_latitude.min(latitude);
                cell.max_latitude = cell.max_latitude.max(latitude);
                cell.min_longitude = cell.min_longitude.min(longitude);
                cell.max_longitude = cell.max_longitude.max(longitude);
            }
        }
    }

    let mut parents: Vec<usize> = (0..positions.len()).collect();
    fn find(parents: &mut [usize], index: usize) -> usize {
        let mut root = index;
        while parents[root] != root {
            root = parents[root];
        }
        let mut current = index;
        while parents[current] != root {
            let next = parents[current];
            parents[current] = root;
            current = next;
        }
        root
    }
    fn union(parents: &mut [usize], a: usize, b: usize) {
        let root_a = find(parents, a);
        let root_b = find(parents, b);
        if root_a != root_b {
            parents[root_a.max(root_b)] = root_a.min(root_b);
        }
    }

    for cell in cells.values() {
        for index in 1..cell.members.len() {
            union(&mut parents, cell.members[0], cell.members[index]);
        }
    }

    let bounds_distance = |a: &Cell, b: &Cell| {
        let latitude = a.min_latitude.max(b.min_latitude.min(a.max_latitude));
        let other_latitude = b.min_latitude.max(latitude.min(b.max_latitude));
        let longitude = a.min_longitude.max(b.min_longitude.min(a.max_longitude));
        let other_longitude = b.min_longitude.max(longitude.min(b.max_longitude));
        distance(latitude, longitude, other_latitude, other_longitude)
    };

    for (key, cell) in &cells {
        let row = key.0;
        let longitude = positions[cell.members[0]].1;
        for neighbor_row in row - reach..=row + reach {
            let column = column_of(longitude, neighbor_row);
            for neighbor_column in column - reach - 1..=column + reach + 1 {
                let neighbor_key = (neighbor_row, neighbor_column);
                if neighbor_key == *key {
                    continue;
                }
                let Some(neighbor) = cells.get(&neighbor_key) else {
                    continue;
                };
                if find(&mut parents, cell.members[0]) == find(&mut parents, neighbor.members[0]) {
                    continue;
                }
                if bounds_distance(cell, neighbor) > threshold_meters {
                    continue;
                }
                'search: for &index in &cell.members {
                    let (latitude, longitude) = positions[index];
                    for &other_index in &neighbor.members {
                        let (other_latitude, other_longitude) = positions[other_index];
                        if distance(latitude, longitude, other_latitude, other_longitude) > threshold_meters {
                            continue;
                        }
                        union(&mut parents, index, other_index);
                        break 'search;
                    }
                }
            }
        }
    }

    let mut groups: indexmap::IndexMap<usize, Vec<usize>> = indexmap::IndexMap::new();
    for index in 0..positions.len() {
        let root = find(&mut parents, index);
        groups.entry(root).or_default().push(index);
    }
    groups.into_values().collect()
}
