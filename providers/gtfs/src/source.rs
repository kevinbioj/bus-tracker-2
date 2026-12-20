use std::collections::{BTreeSet, HashMap, HashSet};
use std::sync::{Arc, Mutex};

use anyhow::Result;
use indexmap::IndexMap;

use crate::config::{ExcludeScheduled, JourneyView, SourceOptions};
use crate::download::{DownloadedArchive, Freshness, download_archive, fetch_freshness, trim_zip_trailing_bytes};
use crate::jobs::line_paths::build_encoded_line_paths;
use crate::model::gtfs::StaticGtfs;
use crate::model::journey::Journey;
use crate::model::rt::{Alert, TripDescriptor, VehicleDescriptor};
use crate::util::date::Day;
use crate::util::js::ref_part;
use crate::util::log::Logger;
use crate::util::refs;
use crate::util::time::{instant_string, now_ms};

pub const MAX_TERMINUS_GRACE_MS: i64 = 120_000;
pub const DEFAULT_TRIP_UPDATE_TTL_MS: i64 = 10 * 60 * 1000;
const RESOURCE_RECHECK_MS: i64 = 60 * 60 * 1000;

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct JourneyKey {
    pub date: Day,
    pub trip: u32,
}

pub struct Gtfs {
    pub st: Arc<StaticGtfs>,
    pub journeys: IndexMap<JourneyKey, Journey>,
    pub imported_at_ms: i64,
}

#[derive(Clone)]
pub struct LoadedResource {
    pub freshness: Freshness,
    pub hash: String,
    pub checked_at_ms: i64,
}

#[derive(Clone, Copy)]
pub struct BearingTrack {
    pub latitude: f64,
    pub longitude: f64,
    pub bearing: Option<f64>,
}

#[derive(Default)]
pub struct SourceState {
    pub gtfs: Option<Gtfs>,
    pub resource: Option<LoadedResource>,
    pub failed_resource: Option<LoadedResource>,
    pub line_paths: Vec<(String, String)>,
    pub last_compute_at_ms: Option<i64>,
    pub observed_network_refs: BTreeSet<String>,
    pub observed_entity_types: HashMap<String, BTreeSet<&'static str>>,
    pub canceled_journey_keys: HashSet<JourneyKey>,
    pub computed_journey_publications: HashMap<String, JourneyKey>,
    pub bearing_tracks: HashMap<String, BearingTrack>,
    pub service_alerts: Vec<(String, Alert)>,
    pub realtime_cache: HashMap<String, (i64, Arc<crate::download::FeedContents>)>,
    pub modified_journey_keys: indexmap::IndexSet<JourneyKey>,
    pub realtime_stop_areas: IndexMap<Arc<str>, crate::model::gtfs::StopArea>,
}

pub struct Source {
    pub id: &'static str,
    pub options: SourceOptions,
    pub log: Logger,
    pub state: Mutex<SourceState>,
}

fn parse_http_date(value: Option<&str>) -> Option<i64> {
    let value = value?;
    jiff::fmt::rfc2822::parse(value)
        .map(|zoned| zoned.timestamp().as_millisecond())
        .ok()
        .or_else(|| value.parse::<jiff::Timestamp>().ok().map(|timestamp| timestamp.as_millisecond()))
}

fn same_instant(a: Option<i64>, b: Option<i64>) -> bool {
    matches!((a, b), (Some(a), Some(b)) if a == b)
}

pub fn system_today() -> Day {
    let zone = jiff::tz::TimeZone::system();
    let timestamp = jiff::Timestamp::from_millisecond(now_ms()).unwrap();
    let datetime = zone.to_datetime(timestamp);
    Day::from_ymd(datetime.year() as i32, datetime.month() as u32, datetime.day() as u32)
}

fn system_hour() -> i32 {
    let zone = jiff::tz::TimeZone::system();
    let timestamp = jiff::Timestamp::from_millisecond(now_ms()).unwrap();
    zone.to_datetime(timestamp).hour() as i32
}

impl Source {
    pub fn new(options: SourceOptions) -> Source {
        Source { id: options.id, log: Logger::new(options.id), options, state: Mutex::new(SourceState::default()) }
    }

    pub fn network_ref(
        &self,
        journey: Option<&JourneyView>,
        vehicle: Option<&VehicleDescriptor>,
        trip: Option<&TripDescriptor>,
    ) -> Option<String> {
        (self.options.get_network_ref)(journey, vehicle, trip).map(|value| ref_part(&value))
    }

    pub fn operator_ref(&self, journey: Option<&JourneyView>, vehicle: Option<&VehicleDescriptor>) -> Option<String> {
        self.options.get_operator_ref.as_ref()?(journey, vehicle).map(|value| ref_part(&value))
    }

    pub fn trip_ref_of(&self, trip_id: &str) -> String {
        match &self.options.map_trip_ref {
            Some(map) => map(trip_id),
            None => trip_id.to_owned(),
        }
    }

    pub fn stop_ref_id_of(&self, stop_id: &str) -> String {
        match &self.options.map_stop_ref {
            Some(map) => map(stop_id),
            None => stop_id.to_owned(),
        }
    }

    pub fn line_ref_id_of(&self, route_id: &str) -> String {
        match &self.options.map_line_ref {
            Some(map) => map(route_id),
            None => route_id.to_owned(),
        }
    }

    pub fn line_ref_of(&self, network_ref: &str, route_id: &str) -> String {
        refs::line_ref(network_ref, &self.line_ref_id_of(route_id))
    }

    pub fn stop_ref_of(&self, network_ref: &str, stop_id: &str) -> String {
        refs::stop_point_ref(network_ref, &self.stop_ref_id_of(stop_id))
    }

    pub fn journey_ref_of(&self, network_ref: &str, trip_id: &str) -> String {
        refs::service_journey_ref(network_ref, &self.trip_ref_of(trip_id))
    }

    pub fn network_refs(&self, state: &SourceState) -> Vec<String> {
        if !state.observed_network_refs.is_empty() {
            return state.observed_network_refs.iter().cloned().collect();
        }
        match self.network_ref(None, None, None) {
            Some(network_ref) if !network_ref.is_empty() => vec![network_ref],
            _ => Vec::new(),
        }
    }

    pub fn schedule_journeys(&self, gtfs: &mut Gtfs, dates: &[Day], now: i64) -> usize {
        if matches!(self.options.exclude_scheduled, ExcludeScheduled::Always) {
            return 0;
        }
        let st = gtfs.st.clone();
        let mut scheduled = 0;
        for trip in st.valid_trips() {
            if let ExcludeScheduled::When(predicate) = &self.options.exclude_scheduled
                && predicate(st.trip(trip), st.route_of(st.trip(trip)))
            {
                continue;
            }
            for &date in dates {
                let key = JourneyKey { date, trip };
                if gtfs.journeys.contains_key(&key) {
                    continue;
                }
                let Some(journey) = Journey::scheduled(&st, trip, date, false) else {
                    continue;
                };
                if now > journey.last_call_departure_ms {
                    continue;
                }
                gtfs.journeys.insert(key, journey);
                scheduled += 1;
            }
        }
        scheduled
    }

    pub fn compute_next_journeys(&self) {
        let mut state = self.state.lock().unwrap();
        let Some(gtfs) = state.gtfs.as_mut() else {
            self.log.warn("No GTFS loaded, skipped scheduling the next day", None);
            return;
        };
        let started = std::time::Instant::now();
        let date = system_today();
        let count = self.schedule_journeys(gtfs, &[date], now_ms());
        self.log.info(&format!("Scheduled {count} journeys for {date} in {}ms", started.elapsed().as_millis()));
    }

    pub fn sweep_journeys(&self) {
        let mut state = self.state.lock().unwrap();
        let Some(gtfs) = state.gtfs.as_mut() else {
            return;
        };
        let now = now_ms();
        let before = gtfs.journeys.len();
        gtfs.journeys.retain(|_, journey| now - MAX_TERMINUS_GRACE_MS <= journey.last_call_departure_ms);
        let swept = before - gtfs.journeys.len();
        if swept > 0 {
            self.log.info(&format!("Swept {swept} outdated journeys"));
        }
    }

    pub async fn import_gtfs(self: &Arc<Self>, updating: bool, keep_if_unchanged: bool) -> Result<bool> {
        let started = std::time::Instant::now();
        let directory = tempfile_dir(self.id)?;
        let result = self.import_into(&directory, updating, keep_if_unchanged, started).await;
        let _ = std::fs::remove_dir_all(&directory);
        result
    }

    async fn import_into(
        self: &Arc<Self>,
        directory: &std::path::Path,
        updating: bool,
        keep_if_unchanged: bool,
        started: std::time::Instant,
    ) -> Result<bool> {
        let today = system_today();
        let service_window = (today.add(-1), today.add(7));
        let archive_path = directory.join("resource.zip");
        let DownloadedArchive { freshness, hash } =
            download_archive(&self.options.static_href, self.options.static_auth.as_ref(), &archive_path).await?;
        let checked_at_ms = now_ms();
        let archive = LoadedResource { freshness, hash, checked_at_ms };

        {
            let mut state = self.state.lock().unwrap();
            if state.failed_resource.as_ref().is_some_and(|failed| failed.hash == archive.hash) {
                state.failed_resource = Some(archive);
                self.log.info(&format!(
                    "GTFS unchanged since its failed import, skipped (checked in {}ms)",
                    started.elapsed().as_millis()
                ));
                return Ok(false);
            }
            if keep_if_unchanged && state.resource.as_ref().is_some_and(|resource| resource.hash == archive.hash) {
                state.resource = Some(archive);
                state.failed_resource = None;
                self.log.info(&format!(
                    "GTFS unchanged upstream, kept the loaded one (checked in {}ms)",
                    started.elapsed().as_millis()
                ));
                return Ok(false);
            }
        }

        let source = self.clone();
        let path = archive_path.clone();
        let imported = tokio::task::spawn_blocking(move || -> Result<(Gtfs, Vec<(String, String)>)> {
            trim_zip_trailing_bytes(&path)?;
            let st = crate::import::import_gtfs(&path, &source.options.gtfs, service_window)?;
            let _ = std::fs::remove_file(&path);
            let mut gtfs = Gtfs { st: Arc::new(st), journeys: IndexMap::new(), imported_at_ms: now_ms() };
            let line_paths = build_encoded_line_paths(&source, &gtfs.st);
            let now = now_ms();
            let today = system_today();
            let dates: Vec<Day> = if system_hour() < 6 { vec![today.add(-1), today] } else { vec![today] };
            source.schedule_journeys(&mut gtfs, &dates, now);
            Ok((gtfs, line_paths))
        })
        .await?;

        let mut state = self.state.lock().unwrap();
        match imported {
            Ok((gtfs, line_paths)) => {
                self.log.info(&format!(
                    "GTFS {} in {}ms: {} journeys, {} line paths (window {} → {})",
                    if updating { "updated" } else { "imported" },
                    started.elapsed().as_millis(),
                    gtfs.journeys.len(),
                    line_paths.len(),
                    service_window.0,
                    service_window.1,
                ));
                let imported_at_ms = gtfs.imported_at_ms;
                state.line_paths = line_paths;
                state.gtfs = Some(gtfs);
                state.resource = Some(LoadedResource { checked_at_ms: imported_at_ms, ..archive });
                state.failed_resource = None;
                Ok(true)
            }
            Err(error) => {
                state.failed_resource = Some(LoadedResource { checked_at_ms, ..archive });
                Err(error)
            }
        }
    }

    pub async fn update_gtfs(self: &Arc<Self>) -> Result<bool> {
        let (failed, loaded, resource, window) = {
            let state = self.state.lock().unwrap();
            (
                state.failed_resource.clone(),
                state.gtfs.is_some(),
                state.resource.clone(),
                state.gtfs.as_ref().and_then(|gtfs| gtfs.st.service_window),
            )
        };
        if let Some(failed) = failed {
            if !self.is_resource_stale(&failed).await {
                return Ok(false);
            }
            self.log.info("GTFS changed upstream since its failed import, retrying");
            return self.import_gtfs(loaded, true).await;
        }
        let (true, Some(resource)) = (loaded, resource) else {
            self.log.info("GTFS not loaded yet, importing");
            return self.import_gtfs(false, false).await;
        };
        if let Some((_, to)) = window
            && to < system_today().add(7)
        {
            self.log.info(&format!("GTFS service window ended on {to}, updating"));
            return self.import_gtfs(true, false).await;
        }
        if !self.is_resource_stale(&resource).await {
            return Ok(false);
        }
        self.log.info("GTFS changed upstream, updating");
        self.import_gtfs(true, true).await
    }

    async fn is_resource_stale(&self, resource: &LoadedResource) -> bool {
        let expired = || now_ms() - resource.checked_at_ms >= RESOURCE_RECHECK_MS;
        let result = match self.options.stale_check {
            crate::config::StaleCheck::Freshness => {
                if resource.freshness.last_modified.is_none() && resource.freshness.etag.is_none() {
                    return expired();
                }
                self.is_stale_by_freshness(resource).await
            }
            crate::config::StaleCheck::Zenbus => {
                fetch_freshness(&self.options.static_href, self.options.static_auth.as_ref(), reqwest::Method::HEAD)
                    .await
                    .map(|published| {
                        is_zenbus_stale(published.last_modified.as_deref(), resource.freshness.last_modified.as_deref())
                    })
            }
            crate::config::StaleCheck::Pysae => self.is_pysae_stale(resource).await,
        };
        match result {
            Ok(stale) => stale,
            Err(error) => {
                self.log.warn("Failed to check GTFS staleness, relying on the last check", Some(&error));
                expired()
            }
        }
    }

    async fn is_stale_by_freshness(&self, resource: &LoadedResource) -> Result<bool> {
        let href = &self.options.static_href;
        let mut published = fetch_freshness(href, self.options.static_auth.as_ref(), reqwest::Method::HEAD).await?;
        if published.last_modified.is_none() && published.etag.is_none() {
            published = fetch_freshness(href, self.options.static_auth.as_ref(), reqwest::Method::GET).await?;
        }
        Ok(published != resource.freshness)
    }

    async fn is_pysae_stale(&self, resource: &LoadedResource) -> Result<bool> {
        let listing = pysae_listing_url(&self.options.static_href)?;
        let response = crate::download::http()
            .get(crate::download::fetched_url(&listing))
            .timeout(std::time::Duration::from_secs(30))
            .send()
            .await?;
        if !response.status().is_success() {
            anyhow::bail!("Unable to list Pysae GTFS of '{listing}' (status {}).", response.status().as_u16());
        }
        let list: Vec<serde_json::Value> = serde_json::from_slice(&response.bytes().await?)?;
        pysae_is_stale(&list, resource.freshness.last_modified.as_deref())
    }

    pub fn imported_at_string(state: &SourceState) -> Option<String> {
        state.gtfs.as_ref().map(|gtfs| instant_string(gtfs.imported_at_ms))
    }
}

pub fn pysae_listing_url(href: &str) -> Result<String> {
    let group = regex::Regex::new(r"/groups/([^/]+)/gtfs")
        .unwrap()
        .captures(href)
        .map(|captures| captures[1].to_owned())
        .ok_or_else(|| anyhow::anyhow!("No Pysae group in '{href}'."))?;
    let origin = url::Url::parse(href)?.origin().ascii_serialization();
    Ok(format!("{origin}/api/v4/groups/{group}/gtfs"))
}

pub fn pysae_is_stale(list: &[serde_json::Value], last_modified: Option<&str>) -> Result<bool> {
    let mut current: Option<&serde_json::Value> = None;
    for gtfs in list.iter().filter(|gtfs| !gtfs["published"].is_null()) {
        let newer = match current {
            None => true,
            Some(latest) => match (gtfs["published"].as_f64(), latest["published"].as_f64()) {
                (Some(a), Some(b)) => a > b,
                _ => gtfs["published"].as_str() > latest["published"].as_str(),
            },
        };
        if newer {
            current = Some(gtfs);
        }
    }
    let current = current.ok_or_else(|| anyhow::anyhow!("No published Pysae GTFS."))?;
    let modified = current["mod_time"]
        .as_str()
        .and_then(|value| value.parse::<jiff::Timestamp>().ok())
        .map(|timestamp| timestamp.as_millisecond().div_euclid(1000) * 1000);
    Ok(!same_instant(modified, parse_http_date(last_modified)))
}

pub fn is_zenbus_stale(published: Option<&str>, loaded: Option<&str>) -> bool {
    !same_instant(parse_http_date(published), parse_http_date(loaded))
}

fn tempfile_dir(id: &str) -> Result<std::path::PathBuf> {
    let base = std::env::temp_dir();
    for attempt in 0..100u32 {
        let candidate = base.join(format!("bt-gtfs_{id}_{}_{attempt}", std::process::id()));
        if std::fs::create_dir(&candidate).is_ok() {
            return Ok(candidate);
        }
    }
    anyhow::bail!("Unable to create a temporary directory")
}

pub fn network_resolver<'a>(source: &'a Source, st: &'a StaticGtfs) -> impl FnMut(u32) -> Option<String> + 'a {
    let today = system_today();
    let mut cache: HashMap<u32, Option<String>> = HashMap::new();
    move |trip| {
        cache
            .entry(trip)
            .or_insert_with(|| {
                let journey = Journey::scheduled(st, trip, today, true).unwrap();
                source.network_ref(Some(&JourneyView { gtfs: st, journey: &journey }), None, None)
            })
            .clone()
    }
}
