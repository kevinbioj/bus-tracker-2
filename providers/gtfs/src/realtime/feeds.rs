use std::collections::HashMap;
use std::sync::Arc;
use std::time::Duration;

use anyhow::{Result, bail};
use indexmap::IndexMap;
use prost::Message;

use crate::config::{MapRealtime, SourceOptions};
use crate::geometry::shape::Shape;
use crate::health::FeedReading;
use crate::realtime::rt::{Alert, FeedMessage, TripModifications, TripUpdate, VehiclePosition};
use crate::realtime::stop::{RealtimeStop, stop_from_rt};
use crate::static_gtfs::StaticGtfs;
use crate::util::log::Logger;
use crate::util::redact::redact_href;
use crate::util::time::now_ms;

#[derive(Default)]
pub struct FeedContents {
    pub trip_updates: Vec<TripUpdate>,
    pub vehicle_positions: Vec<VehiclePosition>,
    pub trip_modifications: Vec<(String, TripModifications)>,
    pub alerts: Vec<(String, Alert)>,
    pub shapes: Vec<Arc<Shape>>,
    pub stops: Vec<RealtimeStop>,
}

#[derive(Default)]
pub struct RealtimeContents {
    pub feeds: Vec<Arc<FeedContents>>,
    pub failed_feed_count: usize,
    pub observed: Vec<(String, Vec<&'static str>)>,
    pub readings: Vec<(String, FeedReading)>,
}

impl RealtimeContents {
    pub fn trip_updates(&self) -> impl Iterator<Item = &TripUpdate> {
        self.feeds.iter().flat_map(|feed| feed.trip_updates.iter())
    }

    pub fn vehicle_positions(&self) -> impl Iterator<Item = &VehiclePosition> {
        self.feeds.iter().flat_map(|feed| feed.vehicle_positions.iter())
    }

    pub fn trip_modifications(&self) -> Vec<(String, TripModifications)> {
        self.feeds.iter().flat_map(|feed| feed.trip_modifications.iter().cloned()).collect()
    }

    pub fn alerts(&self) -> Vec<(String, Alert)> {
        self.feeds.iter().flat_map(|feed| feed.alerts.iter().cloned()).collect()
    }

    pub fn stops(&self) -> IndexMap<String, RealtimeStop> {
        let mut stops = IndexMap::new();
        for feed in &self.feeds {
            for stop in &feed.stops {
                stops.insert(stop.id.clone(), stop.clone());
            }
        }
        stops
    }

    pub fn shapes(&self) -> HashMap<String, Arc<Shape>> {
        let mut shapes = HashMap::new();
        for feed in &self.feeds {
            for shape in &feed.shapes {
                shapes.insert(shape.id.to_string(), shape.clone());
            }
        }
        shapes
    }
}

#[derive(Default)]
pub struct FeedCache {
    feeds: HashMap<String, (i64, Arc<FeedContents>)>,
}

fn mapped<T>(map: &Option<MapRealtime<T>>, value: T, gtfs: Option<&StaticGtfs>) -> Option<T> {
    match (map, gtfs) {
        (Some(map), Some(gtfs)) => map(value, gtfs),
        _ => Some(value),
    }
}

fn parse_feed(
    feed: FeedMessage,
    options: &SourceOptions,
    gtfs: Option<&StaticGtfs>,
) -> (FeedContents, Vec<&'static str>) {
    let header_timestamp = feed.header.timestamp.unwrap_or(0);
    let mut contents = FeedContents::default();
    for entity in feed.entity {
        if let Some(trip_update) = entity.trip_update {
            let Some(mut trip_update) = mapped(&options.map_trip_update, trip_update, gtfs) else {
                continue;
            };
            if trip_update.timestamp.unwrap_or(0) == 0 {
                trip_update.timestamp = Some(header_timestamp);
            }
            contents.trip_updates.push(trip_update);
        }
        if let Some(vehicle) = entity.vehicle {
            let Some(mut vehicle) = mapped(&options.map_vehicle_position, vehicle, gtfs) else {
                continue;
            };
            if vehicle.timestamp.unwrap_or(0) == 0 {
                vehicle.timestamp = Some(header_timestamp);
            }
            contents.vehicle_positions.push(vehicle);
        }
        if let Some(modifications) = entity.trip_modifications {
            contents.trip_modifications.push((entity.id.clone(), modifications));
        }
        if let Some(alert) = entity.alert {
            let Some(alert) = mapped(&options.map_alert, alert, gtfs) else {
                continue;
            };
            contents.alerts.push((entity.id.clone(), alert));
        }
        if let Some(shape) = entity.shape
            && let (Some(id), Some(polyline)) = (shape.shape_id.as_deref(), shape.encoded_polyline.as_deref())
            && let Some(shape) = Shape::from_polyline(id, polyline)
        {
            contents.shapes.retain(|existing| existing.id != shape.id);
            contents.shapes.push(Arc::new(shape));
        }
        if let Some(stop) = entity.stop
            && let Some(stop) = stop_from_rt(&stop)
        {
            contents.stops.retain(|existing| existing.id != stop.id);
            contents.stops.push(stop);
        }
    }
    let observed = [
        ("TRIP_UPDATES", contents.trip_updates.is_empty()),
        ("VEHICLE_POSITIONS", contents.vehicle_positions.is_empty()),
        ("TRIP_MODIFICATIONS", contents.trip_modifications.is_empty()),
        ("SERVICE_ALERTS", contents.alerts.is_empty()),
    ]
    .into_iter()
    .filter(|(_, empty)| !empty)
    .map(|(kind, _)| kind)
    .collect();
    (contents, observed)
}

pub async fn download(
    options: &SourceOptions,
    gtfs: Option<&StaticGtfs>,
    cache: &mut FeedCache,
    log: &Logger,
    timeout: Duration,
) -> RealtimeContents {
    let resources = &options.realtime_resources;
    let now = now_ms();
    let cached: Vec<Option<(i64, Arc<FeedContents>)>> =
        resources.iter().map(|resource| cache.feeds.get(&resource.href).cloned()).collect();
    let results = futures_util::future::join_all(resources.iter().zip(&cached).map(|(resource, cached)| async move {
        if let (Some(poll_ms), Some((at, _))) = (resource.poll_ms, cached)
            && now - at < poll_ms
        {
            return None;
        }
        Some(fetch_feed(&resource.href, timeout).await)
    }))
    .await;

    let mut contents = RealtimeContents::default();
    for (cached, result) in cached.iter().zip(&results) {
        if result.is_none() {
            contents.feeds.push(cached.clone().unwrap().1);
        }
    }
    for ((resource, cached), result) in resources.iter().zip(cached).zip(results) {
        match result {
            None => {}
            Some(Ok(None)) => {
                let reading = FeedReading::Read { header_timestamp: 0, empty: true, perishable: false };
                contents.readings.push((resource.href.clone(), reading));
            }
            Some(Ok(Some(FeedOutcome::RateLimited))) => {
                contents.failed_feed_count += 1;
                contents.readings.push((resource.href.clone(), FeedReading::Failed));
            }
            Some(Ok(Some(FeedOutcome::Feed(feed)))) => {
                let header_timestamp = feed.header.timestamp.unwrap_or(0);
                let (feed, observed) = parse_feed(feed, options, gtfs);
                let reading = FeedReading::Read {
                    header_timestamp,
                    empty: observed.is_empty(),
                    perishable: observed.iter().any(|kind| matches!(*kind, "TRIP_UPDATES" | "VEHICLE_POSITIONS")),
                };
                contents.readings.push((resource.href.clone(), reading));
                let feed = Arc::new(feed);
                if !observed.is_empty() {
                    contents.observed.push((resource.href.clone(), observed));
                }
                if resource.poll_ms.is_some() {
                    cache.feeds.insert(resource.href.clone(), (now_ms(), feed.clone()));
                }
                contents.feeds.push(feed);
            }
            Some(Err(error)) => {
                contents.readings.push((resource.href.clone(), FeedReading::Failed));
                let href = redact_href(&resource.href).href;
                match (resource.poll_ms, cached) {
                    (Some(_), Some((_, feed))) => {
                        contents.feeds.push(feed);
                        log.warn(
                            &format!("Failed to download real-time feed {href}, serving the last known data"),
                            Some(&error),
                        );
                    }
                    _ => {
                        contents.failed_feed_count += 1;
                        log.error(&format!("Failed to download real-time feed {href}"), Some(&error));
                    }
                }
            }
        }
    }
    contents
}

enum FeedOutcome {
    RateLimited,
    Feed(FeedMessage),
}

async fn fetch_feed(href: &str, timeout: Duration) -> Result<Option<FeedOutcome>> {
    let response = crate::http::get(href).timeout(timeout).send().await?;
    match response.status().as_u16() {
        204 => return Ok(None),
        429 => return Ok(Some(FeedOutcome::RateLimited)),
        status if !response.status().is_success() => bail!("HTTP {status}"),
        _ => {}
    }
    let body = response.bytes().await?;
    Ok(Some(FeedOutcome::Feed(FeedMessage::decode(body)?)))
}
