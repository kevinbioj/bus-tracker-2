use crate::geometry::equirectangular_distance;
use crate::util::js::locale_compare;
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, OnceLock};

use indexmap::IndexMap;
use regex::Regex;
use unicode_normalization::UnicodeNormalization;

use crate::static_gtfs::{Station, Stop, StopArea};

const MAX_SIBLING_DISTANCE_M: f64 = 150.0;
fn normalize_stop_name(name: &str) -> String {
    static DIACRITIC: OnceLock<Regex> = OnceLock::new();
    static SEPARATOR: OnceLock<Regex> = OnceLock::new();
    let diacritic = DIACRITIC.get_or_init(|| Regex::new(r"\p{Diacritic}").unwrap());
    let separator = SEPARATOR.get_or_init(|| Regex::new(r"[^\p{L}\p{N}]+").unwrap());
    let decomposed: String = name.nfd().collect();
    let stripped = diacritic.replace_all(&decomposed, "").to_lowercase();
    separator.replace_all(&stripped, " ").trim().to_owned()
}

fn centroid(stops: &[Stop], members: &[u32]) -> (f64, f64) {
    let mut latitude = 0.0;
    let mut longitude = 0.0;
    for &member in members {
        latitude += stops[member as usize].latitude;
        longitude += stops[member as usize].longitude;
    }
    (latitude / members.len() as f64, longitude / members.len() as f64)
}

pub struct Grouped {
    pub stop_areas: IndexMap<Arc<str>, StopArea>,
    pub area_of_stop: Vec<Option<Arc<str>>>,
}

pub fn group_stop_areas(stops: &[Stop], served: &[u32], stations: &[Station]) -> Grouped {
    let station_by_id: HashMap<&str, &Station> = stations.iter().map(|station| (&*station.id, station)).collect();
    let mut sorted: Vec<u32> = served.to_vec();
    sorted.sort_by(|&a, &b| locale_compare(&stops[a as usize].id, &stops[b as usize].id));

    let mut by_station: IndexMap<Arc<str>, Vec<u32>> = IndexMap::new();
    let mut orphans_by_name: IndexMap<String, Vec<u32>> = IndexMap::new();
    for &stop in &sorted {
        let station = stops[stop as usize].parent_station_id.as_deref().and_then(|parent| station_by_id.get(parent));
        if let Some(station) = station {
            by_station.entry(station.id.clone()).or_default().push(stop);
            continue;
        }
        orphans_by_name.entry(normalize_stop_name(&stops[stop as usize].name)).or_default().push(stop);
    }

    let mut stop_areas: IndexMap<Arc<str>, StopArea> = IndexMap::new();
    let mut area_of_stop: Vec<Option<Arc<str>>> = vec![None; stops.len()];
    let mut register =
        |id: Arc<str>, name: Arc<str>, code: Option<Box<str>>, members: Vec<u32>, positioned_by: &[u32]| {
            let (latitude, longitude) = centroid(stops, positioned_by);
            for &member in &members {
                area_of_stop[member as usize] = Some(id.clone());
            }
            stop_areas.insert(id.clone(), StopArea { id, name, code, latitude, longitude, stops: members });
        };

    for (station_id, served_members) in by_station {
        let station = station_by_id[&*station_id];
        let served_ids: HashSet<u32> = served_members.iter().copied().collect();
        let unserved: Vec<u32> = station.platforms.iter().copied().filter(|stop| !served_ids.contains(stop)).collect();
        let members = if unserved.is_empty() {
            served_members.clone()
        } else {
            let mut all: Vec<u32> = served_members.iter().copied().chain(unserved).collect();
            all.sort_by(|&a, &b| locale_compare(&stops[a as usize].id, &stops[b as usize].id));
            all
        };
        register(station_id, station.name.clone(), station.code.clone(), members, &served_members);
    }

    for (_, members) in orphans_by_name {
        let mut clusters: Vec<Vec<u32>> = Vec::new();
        for stop in members {
            let position = (stops[stop as usize].latitude, stops[stop as usize].longitude);
            match clusters
                .iter_mut()
                .find(|cluster| equirectangular_distance(centroid(stops, cluster), position) <= MAX_SIBLING_DISTANCE_M)
            {
                Some(cluster) => cluster.push(stop),
                None => clusters.push(vec![stop]),
            }
        }
        for cluster in clusters {
            let first = &stops[cluster[0] as usize];
            // Des arrêts rapprochés par leur nom n'ont pas de station, donc pas de code commun.
            let code = first.code.clone().filter(|_| cluster.len() == 1);
            let positioned_by = cluster.clone();
            register(first.id.clone(), first.name.clone(), code, cluster, &positioned_by);
        }
    }

    Grouped { stop_areas, area_of_stop }
}
