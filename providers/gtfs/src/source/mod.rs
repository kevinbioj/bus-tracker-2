pub mod run;

use std::collections::{BTreeSet, HashMap, HashSet};
use std::sync::{Arc, Mutex};

use anyhow::Result;
use indexmap::IndexMap;

use crate::config::{ExcludeScheduled, JourneyView, SourceOptions};
use crate::health::FeedHealths;
use crate::journeys::compute::ComputeMemory;
use crate::journeys::journey::Journey;
use crate::journeys::{JourneyKey, TERMINUS_GRACE_MS};
use crate::realtime::rt::{Alert, TripDescriptor, VehicleDescriptor};
use crate::static_gtfs::StaticGtfs;
use crate::static_gtfs::resource::{self, Archive, LoadedResource};
use crate::util::date::Day;
use crate::util::js::ref_part;
use crate::util::log::Logger;
use crate::util::refs;
use crate::util::time::{now_ms, system_hour, system_today};

pub struct Gtfs {
    pub st: Arc<StaticGtfs>,
    pub journeys: IndexMap<JourneyKey, Journey>,
    pub imported_at_ms: i64,
    pub last_service_day: Option<Day>,
}

#[derive(Default)]
pub struct SourceState {
    pub gtfs: Option<Gtfs>,
    pub resource: Option<LoadedResource>,
    pub failed_resource: Option<LoadedResource>,
    pub static_failing_since: Option<i64>,
    pub feed_healths: FeedHealths,
    pub observed_network_refs: BTreeSet<String>,
    pub observed_entity_types: HashMap<String, BTreeSet<&'static str>>,
    pub canceled_journey_keys: HashSet<JourneyKey>,
    pub compute: ComputeMemory,
    pub service_alerts: Vec<(String, Alert)>,
    pub modified_journey_keys: indexmap::IndexSet<JourneyKey>,
    pub realtime_stop_areas: IndexMap<Arc<str>, crate::static_gtfs::StopArea>,
    pub stop_area_refs: Vec<String>,
}

pub struct Source {
    pub id: &'static str,
    pub options: SourceOptions,
    pub log: Logger,
    pub state: Mutex<SourceState>,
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

    pub fn journey_network_ref(&self, st: &StaticGtfs, journey: &Journey) -> Option<String> {
        let view = JourneyView { gtfs: st, journey };
        self.network_ref(Some(&view), journey.vehicle_descriptor(), journey.trip_descriptor())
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
                && predicate(st.route_of(st.trip(trip)))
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
        gtfs.journeys.retain(|_, journey| now - TERMINUS_GRACE_MS <= journey.last_call_departure_ms);
        let swept = before - gtfs.journeys.len();
        if swept > 0 {
            self.log.info(&format!("Swept {swept} outdated journeys"));
        }
    }

    pub async fn import_gtfs(self: &Arc<Self>, updating: bool, keep_if_unchanged: bool) -> Result<bool> {
        let started = std::time::Instant::now();
        let service_window = resource::service_window(system_today());
        let archive = Archive::download(self.id, &self.options).await?;

        {
            let mut state = self.state.lock().unwrap();
            if state.failed_resource.as_ref().is_some_and(|failed| failed.hash == archive.resource.hash) {
                state.failed_resource = Some(archive.resource.clone());
                self.log.info(&format!(
                    "GTFS unchanged since its failed import, skipped (checked in {}ms)",
                    started.elapsed().as_millis()
                ));
                return Ok(false);
            }
            if keep_if_unchanged
                && state.resource.as_ref().is_some_and(|resource| resource.hash == archive.resource.hash)
            {
                state.resource = Some(archive.resource.clone());
                state.failed_resource = None;
                self.log.info(&format!(
                    "GTFS unchanged upstream, kept the loaded one (checked in {}ms)",
                    started.elapsed().as_millis()
                ));
                return Ok(false);
            }
        }

        let source = self.clone();
        let path = archive.path.clone();
        let imported = tokio::task::spawn_blocking(move || -> Result<Gtfs> {
            resource::trim_zip_trailing_bytes(&path)?;
            let st = crate::static_gtfs::import::import_gtfs(&path, &source.options.gtfs, service_window)?;
            let _ = std::fs::remove_file(&path);
            let last_service_day = st.last_service_day();
            let mut gtfs =
                Gtfs { st: Arc::new(st), journeys: IndexMap::new(), imported_at_ms: now_ms(), last_service_day };
            let today = system_today();
            let dates: Vec<Day> = if system_hour() < 6 { vec![today.add(-1), today] } else { vec![today] };
            source.schedule_journeys(&mut gtfs, &dates, now_ms());
            Ok(gtfs)
        })
        .await?;

        let mut state = self.state.lock().unwrap();
        match imported {
            Ok(gtfs) => {
                self.log.info(&format!(
                    "GTFS {} in {}ms: {} journeys (window {} → {})",
                    if updating { "updated" } else { "imported" },
                    started.elapsed().as_millis(),
                    gtfs.journeys.len(),
                    service_window.0,
                    service_window.1,
                ));
                state.resource =
                    Some(LoadedResource { checked_at_ms: gtfs.imported_at_ms, ..archive.resource.clone() });
                state.gtfs = Some(gtfs);
                state.failed_resource = None;
                Ok(true)
            }
            Err(error) => {
                state.failed_resource = Some(archive.resource.clone());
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
            if !resource::is_stale(&self.options, &failed, &self.log).await {
                return Ok(false);
            }
            self.log.info("GTFS changed upstream since its failed import, retrying");
            return self.import_gtfs(loaded, true).await;
        }
        let (true, Some(resource)) = (loaded, resource) else {
            self.log.info("GTFS not loaded yet, importing");
            return self.import_gtfs(false, false).await;
        };
        if let Some(window) = window
            && resource::window_ended(window, system_today())
        {
            self.log.info(&format!("GTFS service window ended on {}, updating", window.1));
            return self.import_gtfs(true, false).await;
        }
        if !resource::is_stale(&self.options, &resource, &self.log).await {
            return Ok(false);
        }
        self.log.info("GTFS changed upstream, updating");
        self.import_gtfs(true, true).await
    }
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
