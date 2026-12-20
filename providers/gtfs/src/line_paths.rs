use std::collections::HashSet;
use std::sync::Arc;

use indexmap::{IndexMap, IndexSet};
use redis::aio::ConnectionManager;

use crate::geometry::polyline::{LINE_PATH_FACTOR, encode_points};
use crate::geometry::shape::Shape;
use crate::source::{Source, network_resolver};
use crate::static_gtfs::StaticGtfs;
use crate::util::js::js_round;
use crate::util::refs::line_path_ref;
use crate::util::time::now_ms;

type NodeKey = (i64, i64);
type EdgeKey = (NodeKey, NodeKey);

fn point_key(lat: f64, lon: f64) -> NodeKey {
    (js_round(lat * LINE_PATH_FACTOR) as i64, js_round(lon * LINE_PATH_FACTOR) as i64)
}

fn edge_key(a: NodeKey, b: NodeKey) -> EdgeKey {
    if a < b { (a, b) } else { (b, a) }
}

fn merge_shapes<'a>(shapes: impl Iterator<Item = &'a Shape>) -> Vec<Vec<(f64, f64)>> {
    let mut edges: IndexMap<EdgeKey, (NodeKey, NodeKey)> = IndexMap::new();
    let mut adjacency: IndexMap<NodeKey, IndexSet<EdgeKey>> = IndexMap::new();

    for shape in shapes {
        let mut keys: Vec<NodeKey> = Vec::with_capacity(shape.len());
        for (lat, lon) in shape.points() {
            let key = point_key(lat, lon);
            if keys.last() != Some(&key) {
                keys.push(key);
            }
        }
        for pair in keys.windows(2) {
            let (a, b) = (pair[0], pair[1]);
            if a == b {
                continue;
            }
            let key = edge_key(a, b);
            if edges.contains_key(&key) {
                continue;
            }
            edges.insert(key, (a, b));
            adjacency.entry(a).or_default().insert(key);
            adjacency.entry(b).or_default().insert(key);
        }
    }

    let mut visited: HashSet<EdgeKey> = HashSet::new();
    let mut segments: Vec<Vec<(f64, f64)>> = Vec::new();

    let mut trace = |start: NodeKey, first: EdgeKey, visited: &mut HashSet<EdgeKey>| {
        let mut path = vec![start];
        let mut current = start;
        let mut current_edge = Some(first);
        while let Some(edge_key) = current_edge {
            if visited.contains(&edge_key) {
                break;
            }
            visited.insert(edge_key);
            let (a, b) = edges[&edge_key];
            current = if a == current { b } else { a };
            path.push(current);
            let Some(next_edges) = adjacency.get(&current) else {
                break;
            };
            if next_edges.len() != 2 {
                break;
            }
            current_edge = next_edges.iter().copied().find(|candidate| !visited.contains(candidate));
        }
        if path.len() >= 2 {
            segments.push(
                path.into_iter()
                    .map(|(lat, lon)| (lat as f64 / LINE_PATH_FACTOR, lon as f64 / LINE_PATH_FACTOR))
                    .collect(),
            );
        }
    };

    for (&node, node_edges) in &adjacency {
        if node_edges.len() == 2 {
            continue;
        }
        for &candidate in node_edges {
            if !visited.contains(&candidate) {
                trace(node, candidate, &mut visited);
            }
        }
    }
    for (&candidate, &(a, _)) in &edges {
        if !visited.contains(&candidate) {
            trace(a, candidate, &mut visited);
        }
    }
    segments
}

fn encode_line_path_json(segments: &[Vec<(f64, f64)>]) -> String {
    let encoded: Vec<String> = segments.iter().map(|segment| encode_points(segment, LINE_PATH_FACTOR)).collect();
    crate::util::json::to_json(&serde_json::json!({ "v": 2, "segments": encoded }))
}

fn build_encoded_line_paths(source: &Source, st: &StaticGtfs) -> Vec<(String, String)> {
    let mut network_of = network_resolver(source, st);
    let mut shapes_by_ref: IndexMap<String, IndexSet<u32>> = IndexMap::new();
    for trip_idx in st.valid_trips() {
        let trip = st.trip(trip_idx);
        let Some(shape) = trip.shape else {
            continue;
        };
        let Some(network_ref) = network_of(trip_idx) else {
            continue;
        };
        let reference = line_path_ref(&source.line_ref_of(&network_ref, &st.route_of(trip).id));
        shapes_by_ref.entry(reference).or_default().insert(shape);
    }

    let mut line_paths = Vec::with_capacity(shapes_by_ref.len());
    for (reference, shapes) in shapes_by_ref {
        let segments = merge_shapes(shapes.iter().map(|&shape| &*st.shapes[shape as usize]));
        if !segments.is_empty() {
            line_paths.push((reference, encode_line_path_json(&segments)));
        }
    }
    line_paths
}

const TTL_SECONDS: u64 = 172_800;
const TTL_REFRESH_MS: i64 = 3_600_000;

#[derive(Default)]
pub struct LinePathPublisher {
    imported_at_ms: Option<i64>,
    paths: Arc<Vec<(String, String)>>,
    refreshed_at_ms: i64,
}

impl LinePathPublisher {
    pub async fn publish(&mut self, redis: &mut ConnectionManager, source: &Arc<Source>) -> anyhow::Result<()> {
        let Some((st, imported_at_ms)) =
            source.state.lock().unwrap().gtfs.as_ref().map(|gtfs| (gtfs.st.clone(), gtfs.imported_at_ms))
        else {
            return Ok(());
        };
        if self.imported_at_ms != Some(imported_at_ms) {
            let builder = source.clone();
            self.paths = Arc::new(tokio::task::spawn_blocking(move || build_encoded_line_paths(&builder, &st)).await?);
            self.imported_at_ms = Some(imported_at_ms);
        }
        if self.paths.is_empty() {
            return Ok(());
        }
        let mut pipe = redis::pipe();
        for (reference, json) in self.paths.iter() {
            pipe.cmd("SET").arg(reference).arg(json).arg("EX").arg(TTL_SECONDS).ignore();
        }
        pipe.query_async::<()>(redis).await?;
        self.refreshed_at_ms = now_ms();
        Ok(())
    }

    pub async fn refresh_ttls(&mut self, redis: &mut ConnectionManager) -> redis::RedisResult<()> {
        if self.paths.is_empty() || now_ms() - self.refreshed_at_ms < TTL_REFRESH_MS {
            return Ok(());
        }
        let mut pipe = redis::pipe();
        for (reference, _) in self.paths.iter() {
            pipe.cmd("EXPIRE").arg(reference).arg(TTL_SECONDS).ignore();
        }
        pipe.query_async::<()>(redis).await?;
        self.refreshed_at_ms = now_ms();
        Ok(())
    }
}
