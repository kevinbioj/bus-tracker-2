use std::io::{Seek, SeekFrom, Write};
use std::path::Path;
use std::sync::OnceLock;
use std::time::Duration;

use anyhow::{Result, bail};
use base64::Engine;
use futures_util::StreamExt;
use prost::Message;
use sha2::Digest;

use std::collections::HashMap;
use std::sync::Arc;

use crate::model::rt::{Alert, FeedMessage, TripModifications, TripUpdate, VehiclePosition};
use crate::model::shape::Shape;

pub fn user_agent() -> String {
    let platform = match std::env::consts::OS {
        "macos" => "darwin",
        "windows" => "win32",
        other => other,
    };
    let arch = match std::env::consts::ARCH {
        "x86_64" => "x64",
        "aarch64" => "arm64",
        other => other,
    };
    format!("Bus-Tracker.fr-GTFS/1.0 ({platform} {arch}) fetch")
}

pub fn fetched_url(href: &str) -> String {
    static MIRROR: OnceLock<Option<String>> = OnceLock::new();
    match MIRROR.get_or_init(|| std::env::var("BT_HREF_MIRROR").ok().filter(|mirror| !mirror.is_empty())) {
        Some(mirror) => {
            format!("{mirror}{}", url::form_urlencoded::byte_serialize(href.as_bytes()).collect::<String>())
        }
        None => href.to_owned(),
    }
}

pub fn http() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| reqwest::Client::builder().user_agent(user_agent()).build().expect("http client"))
}

#[derive(Clone, Default, PartialEq, Eq)]
pub struct Freshness {
    pub last_modified: Option<String>,
    pub etag: Option<String>,
}

fn normalize_etag(etag: &str) -> String {
    let etag = etag.strip_prefix("W/").unwrap_or(etag);
    for suffix in ["-gzip\"", "-br\"", "-deflate\"", "-zstd\""] {
        if let Some(stripped) = etag.strip_suffix(suffix) {
            return format!("{stripped}\"");
        }
    }
    etag.to_owned()
}

fn read_freshness(headers: &reqwest::header::HeaderMap) -> Freshness {
    let header = |name: &str| headers.get(name).and_then(|value| value.to_str().ok()).map(str::to_owned);
    Freshness { last_modified: header("last-modified"), etag: header("etag").map(|etag| normalize_etag(&etag)) }
}

fn with_auth(request: reqwest::RequestBuilder, auth: Option<&crate::config::Auth>) -> reqwest::RequestBuilder {
    let mut request = request;
    for (name, value) in auth.map(|auth| auth.headers()).unwrap_or_default() {
        request = request.header(name, value);
    }
    request
}

pub async fn fetch_freshness(
    href: &str,
    auth: Option<&crate::config::Auth>,
    method: reqwest::Method,
) -> Result<Freshness> {
    let response =
        with_auth(http().request(method, fetched_url(href)), auth).timeout(Duration::from_secs(30)).send().await?;
    if !response.status().is_success() {
        bail!("Unable to get response from '{href}' (status {}).", response.status().as_u16());
    }
    Ok(read_freshness(response.headers()))
}

pub struct DownloadedArchive {
    pub freshness: Freshness,
    pub hash: String,
}

pub async fn download_archive(
    href: &str,
    auth: Option<&crate::config::Auth>,
    path: &Path,
) -> Result<DownloadedArchive> {
    let response = with_auth(http().get(fetched_url(href)), auth).timeout(Duration::from_secs(30)).send().await?;
    if !response.status().is_success() {
        bail!("Download from '{href}' failed ({}).", response.status().as_u16());
    }
    let freshness = read_freshness(response.headers());
    let mut file = std::fs::File::create(path)?;
    let mut hasher = sha2::Sha256::new();
    let mut stream = response.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk?;
        hasher.update(&chunk);
        file.write_all(&chunk)?;
    }
    file.flush()?;
    Ok(DownloadedArchive { freshness, hash: base64::engine::general_purpose::STANDARD.encode(hasher.finalize()) })
}

pub fn trim_zip_trailing_bytes(path: &Path) -> Result<()> {
    const EOCD_SIGNATURE: u32 = 0x06054b50;
    const EOCD_MIN_LENGTH: usize = 22;
    const MAX_COMMENT_LENGTH: usize = 0xffff;
    let mut file = std::fs::OpenOptions::new().read(true).write(true).open(path)?;
    let size = file.metadata()?.len() as usize;
    let tail_length = size.min(EOCD_MIN_LENGTH + MAX_COMMENT_LENGTH);
    let mut tail = vec![0u8; tail_length];
    file.seek(SeekFrom::Start((size - tail_length) as u64))?;
    std::io::Read::read_exact(&mut file, &mut tail)?;
    if tail.len() < EOCD_MIN_LENGTH {
        return Ok(());
    }
    let search_end = tail.len() - EOCD_MIN_LENGTH;
    let search_start = search_end.saturating_sub(MAX_COMMENT_LENGTH);
    for offset in (search_start..=search_end).rev() {
        let signature = u32::from_le_bytes(tail[offset..offset + 4].try_into().unwrap());
        if signature != EOCD_SIGNATURE {
            continue;
        }
        let comment_length = u16::from_le_bytes(tail[offset + 20..offset + 22].try_into().unwrap()) as usize;
        let expected = offset + EOCD_MIN_LENGTH + comment_length;
        if expected < tail.len() {
            file.set_len((size - (tail.len() - expected)) as u64)?;
        }
        return Ok(());
    }
    Ok(())
}

#[derive(Default)]
pub struct FeedContents {
    pub trip_updates: Vec<TripUpdate>,
    pub vehicle_positions: Vec<VehiclePosition>,
    pub trip_modifications: Vec<(String, TripModifications)>,
    pub alerts: Vec<(String, Alert)>,
    pub shapes: Vec<Arc<Shape>>,
    pub stops: Vec<crate::model::realtime_stop::RealtimeStop>,
}

#[derive(Default)]
pub struct RealtimeContents {
    pub feeds: Vec<Arc<FeedContents>>,
    pub failed_feed_count: usize,
    pub observed: Vec<(String, Vec<&'static str>)>,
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

    pub fn stops(&self) -> indexmap::IndexMap<String, crate::model::realtime_stop::RealtimeStop> {
        let mut stops = indexmap::IndexMap::new();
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

fn parse_feed(
    feed: FeedMessage,
    options: &crate::config::SourceOptions,
    gtfs: Option<&crate::model::gtfs::StaticGtfs>,
) -> (FeedContents, Vec<&'static str>) {
    let header_timestamp = feed.header.timestamp.unwrap_or(0);
    let mut contents = FeedContents::default();
    for entity in feed.entity {
        if let Some(trip_update) = entity.trip_update {
            let mapped = match (&options.map_trip_update, gtfs) {
                (Some(map), Some(gtfs)) => map(trip_update, gtfs),
                _ => Some(trip_update),
            };
            let Some(mut trip_update) = mapped else {
                continue;
            };
            if trip_update.timestamp.unwrap_or(0) == 0 {
                trip_update.timestamp = Some(header_timestamp);
            }
            contents.trip_updates.push(trip_update);
        }
        if let Some(vehicle) = entity.vehicle {
            let mapped = match (&options.map_vehicle_position, gtfs) {
                (Some(map), Some(gtfs)) => map(vehicle, gtfs),
                _ => Some(vehicle),
            };
            let Some(mut vehicle) = mapped else {
                continue;
            };
            if vehicle.timestamp.unwrap_or(0) == 0 {
                vehicle.timestamp = Some(header_timestamp);
            }
            contents.vehicle_positions.push(vehicle);
        }
        if let Some(modifications) = entity.trip_modifications {
            let mapped = match (&options.map_trip_modifications, gtfs) {
                (Some(map), Some(gtfs)) => map(modifications, gtfs),
                _ => Some(modifications),
            };
            let Some(modifications) = mapped else {
                continue;
            };
            contents.trip_modifications.push((entity.id.clone(), modifications));
        }
        if let Some(alert) = entity.alert {
            let mapped = match (&options.map_alert, gtfs) {
                (Some(map), Some(gtfs)) => map(alert, gtfs),
                _ => Some(alert),
            };
            let Some(alert) = mapped else {
                continue;
            };
            contents.alerts.push((entity.id.clone(), alert));
        }
        if let Some(shape) = entity.shape {
            if let (Some(id), Some(polyline)) = (shape.shape_id.as_deref(), shape.encoded_polyline.as_deref()) {
                if let Some(shape) = Shape::from_polyline(id, polyline) {
                    contents.shapes.retain(|existing| existing.id != shape.id);
                    contents.shapes.push(Arc::new(shape));
                }
            }
        }
        if let Some(stop) = entity.stop
            && let Some(stop) = crate::model::realtime_stop::stop_from_rt(&stop)
        {
            contents.stops.retain(|existing| existing.id != stop.id);
            contents.stops.push(stop);
        }
    }
    let mut observed = Vec::new();
    if !contents.trip_updates.is_empty() {
        observed.push("TRIP_UPDATES");
    }
    if !contents.vehicle_positions.is_empty() {
        observed.push("VEHICLE_POSITIONS");
    }
    if !contents.trip_modifications.is_empty() {
        observed.push("TRIP_MODIFICATIONS");
    }
    if !contents.alerts.is_empty() {
        observed.push("SERVICE_ALERTS");
    }
    (contents, observed)
}

pub async fn download_realtime(source: &crate::source::Source, timeout: Duration) -> RealtimeContents {
    let resources = &source.options.realtime_resources;
    let now = crate::util::time::now_ms();
    let (cached, gtfs): (Vec<Option<(i64, Arc<FeedContents>)>>, _) = {
        let state = source.state.lock().unwrap();
        (
            resources.iter().map(|resource| state.realtime_cache.get(&resource.href).cloned()).collect(),
            state.gtfs.as_ref().map(|gtfs| gtfs.st.clone()),
        )
    };
    let auth = source.options.realtime_auth.as_ref();
    let results = futures_util::future::join_all(resources.iter().zip(&cached).map(|(resource, cached)| async move {
        if let (Some(poll_ms), Some((at, _))) = (resource.poll_ms, cached) {
            if now - at < poll_ms {
                return None;
            }
        }
        Some(fetch_feed(&resource.href, auth, timeout).await)
    }))
    .await;

    let mut contents = RealtimeContents::default();
    for ((_, cached), result) in resources.iter().zip(&cached).zip(&results) {
        if result.is_none() {
            contents.feeds.push(cached.clone().unwrap().1);
        }
    }
    for ((resource, cached), result) in resources.iter().zip(cached).zip(results) {
        match result {
            None => {}
            Some(Ok(None)) => {}
            Some(Ok(Some(FeedOutcome::RateLimited))) => contents.failed_feed_count += 1,
            Some(Ok(Some(FeedOutcome::Feed(feed)))) => {
                let (feed, observed) = parse_feed(feed, &source.options, gtfs.as_deref());
                let feed = Arc::new(feed);
                if !observed.is_empty() {
                    contents.observed.push((resource.href.clone(), observed));
                }
                if resource.poll_ms.is_some() {
                    source
                        .state
                        .lock()
                        .unwrap()
                        .realtime_cache
                        .insert(resource.href.clone(), (crate::util::time::now_ms(), feed.clone()));
                }
                contents.feeds.push(feed);
            }
            Some(Err(error)) => {
                let href = crate::util::redact::redact_href(&resource.href).href;
                match (resource.poll_ms, cached) {
                    (Some(_), Some((_, feed))) => {
                        contents.feeds.push(feed);
                        source.log.warn(
                            &format!("Failed to download real-time feed {href}, serving the last known data"),
                            Some(&error),
                        );
                    }
                    _ => {
                        contents.failed_feed_count += 1;
                        source.log.error(&format!("Failed to download real-time feed {href}"), Some(&error));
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

async fn fetch_feed(href: &str, auth: Option<&crate::config::Auth>, timeout: Duration) -> Result<Option<FeedOutcome>> {
    let response = with_auth(http().get(fetched_url(href)), auth).timeout(timeout).send().await?;
    match response.status().as_u16() {
        204 => return Ok(None),
        429 => return Ok(Some(FeedOutcome::RateLimited)),
        status if !response.status().is_success() => bail!("HTTP {status}"),
        _ => {}
    }
    let body = response.bytes().await?;
    Ok(Some(FeedOutcome::Feed(FeedMessage::decode(body)?)))
}
