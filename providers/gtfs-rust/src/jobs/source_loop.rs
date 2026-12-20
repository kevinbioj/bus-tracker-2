use std::sync::Arc;
use std::time::Duration;

use redis::aio::ConnectionManager;
use tokio::sync::{Mutex as AsyncMutex, Semaphore};

use super::compute_journeys::compute;
use super::journey_paths::JourneyPathPublisher;
use crate::download::download_realtime;
use crate::source::Source;
use crate::util::json::to_json;
use crate::util::time::now_ms;

const UPDATE_INTERVAL_MS: i64 = 600_000;
const FAILED_RESOURCE_CHECK_MS: i64 = 900_000;
const SWEEP_INTERVAL_MS: i64 = 300_000;
const STOP_AREAS_REFRESH_MS: i64 = 3_600_000;
const LINE_PATH_TTL_REFRESH_MS: i64 = 3_600_000;
const LINE_PATH_TTL_SECONDS: u64 = 172_800;
const MIN_WAIT_MS: i64 = 5_000;
const MAX_WAIT_MS: i64 = 120_000;
const JOURNEYS_CHUNK_SIZE: usize = 500;
const STUCK_SOURCE_ITERATION: Duration = Duration::from_secs(60);

#[derive(Default)]
pub struct Resync {
    pending: std::sync::Mutex<std::collections::HashSet<&'static str>>,
}

impl Resync {
    pub fn request(&self, source: &'static str) {
        self.pending.lock().unwrap().insert(source);
    }

    fn take(&self, source: &'static str) -> bool {
        self.pending.lock().unwrap().remove(source)
    }
}

pub struct LoopContext {
    pub provider_id: String,
    pub sources: Vec<Arc<Source>>,
    pub redis: ConnectionManager,
    pub compute_delay_ms: i64,
    pub budget_ms: i64,
    pub compute_limit: Arc<Semaphore>,
    pub resource_limit: Arc<Semaphore>,
    pub update_limit: Arc<Semaphore>,
    pub journey_paths: Arc<AsyncMutex<JourneyPathPublisher>>,
    pub resync: Arc<Resync>,
}

async fn on_connection_lost(context: &LoopContext) {
    context.journey_paths.lock().await.reset();
    for source in &context.sources {
        context.resync.request(source.id);
    }
}

struct LoopState {
    next_update_at: i64,
    last_sweep_at: i64,
    last_stop_areas_publish_at: i64,
    last_line_path_ttl_refresh_at: i64,
    published_realtime_stop_areas: String,
}

pub async fn run_source_loop(source: Arc<Source>, mut context: LoopContext) {
    let now = now_ms();
    let mut state = LoopState {
        next_update_at: now + UPDATE_INTERVAL_MS,
        last_sweep_at: now,
        last_stop_areas_publish_at: now,
        last_line_path_ttl_refresh_at: 0,
        published_realtime_stop_areas: String::new(),
    };

    let loaded = {
        let _permit = context.resource_limit.acquire().await.unwrap();
        load_gtfs(&source, &mut state, source.import_gtfs(false, false).await)
    };
    match loaded {
        Ok(true) => publish_inventory(&source, &mut context, &mut state).await,
        Ok(false) => {}
        Err(error) => source.log.error("GTFS import failed", Some(&error)),
    }

    loop {
        if let Err(error) = refresh_resource(&source, &mut context, &mut state).await {
            source.log.error("GTFS update failed", Some(&error));
        }

        let loaded = source.state.lock().unwrap().gtfs.is_some();
        if loaded && now_ms() - state.last_sweep_at > SWEEP_INTERVAL_MS {
            source.sweep_journeys();
            state.last_sweep_at = now_ms();
        }
        if !loaded {
            tokio::time::sleep(Duration::from_millis(context.compute_delay_ms as u64)).await;
            continue;
        }

        let started = now_ms();
        {
            let _permit = context.compute_limit.clone().acquire_owned().await.unwrap();
            let iteration = run_iteration(&source, &mut context, &mut state);
            if tokio::time::timeout(STUCK_SOURCE_ITERATION, iteration).await.is_err() {
                source.log.error(
                    &format!("Cycle stuck for over {}ms, restarting the provider", STUCK_SOURCE_ITERATION.as_millis()),
                    None,
                );
                std::process::exit(1);
            }
        }
        let duration = now_ms() - started;
        let wait = (context.compute_delay_ms - duration).max(MIN_WAIT_MS).min(MAX_WAIT_MS);
        tokio::time::sleep(Duration::from_millis(wait as u64)).await;
    }
}

fn is_connection_error(error: &redis::RedisError) -> bool {
    error.is_io_error() || error.is_connection_dropped() || error.is_connection_refusal() || error.is_timeout()
}

fn load_gtfs(source: &Source, state: &mut LoopState, result: anyhow::Result<bool>) -> anyhow::Result<bool> {
    let loaded = result.inspect_err(|_| state.next_update_at = now_ms() + FAILED_RESOURCE_CHECK_MS)?;
    if source.state.lock().unwrap().failed_resource.is_some() {
        state.next_update_at = now_ms() + FAILED_RESOURCE_CHECK_MS;
    }
    Ok(loaded)
}

async fn refresh_resource(
    source: &Arc<Source>,
    context: &mut LoopContext,
    state: &mut LoopState,
) -> anyhow::Result<()> {
    if now_ms() < state.next_update_at {
        return Ok(());
    }
    state.next_update_at = now_ms() + UPDATE_INTERVAL_MS;
    let result = {
        let _update = context.update_limit.acquire().await.unwrap();
        let _resource = context.resource_limit.acquire().await.unwrap();
        source.update_gtfs().await
    };
    if load_gtfs(source, state, result)? {
        publish_inventory(source, context, state).await;
    }
    Ok(())
}

async fn run_iteration(source: &Arc<Source>, context: &mut LoopContext, state: &mut LoopState) {
    if context.resync.take(source.id) {
        publish_inventory(source, context, state).await;
    } else if now_ms() - state.last_stop_areas_publish_at > STOP_AREAS_REFRESH_MS {
        super::stop_areas::publish_stop_areas(&mut context.redis, &context.provider_id, source).await;
        state.last_stop_areas_publish_at = now_ms();
    }

    if let Err(error) = compute_and_publish(source, context, state).await {
        if error.downcast_ref::<redis::RedisError>().is_some_and(is_connection_error) {
            on_connection_lost(context).await;
        }
        source.log.error("Cycle failed", Some(&error));
    }
    super::data_sources::publish_data_sources(&mut context.redis, &context.provider_id, &context.sources, false).await;
    super::alerts::publish_service_alerts(&mut context.redis, &context.provider_id, source).await;
}

async fn compute_and_publish(
    source: &Arc<Source>,
    context: &mut LoopContext,
    state: &mut LoopState,
) -> anyhow::Result<()> {
    let now = now_ms();
    let started = std::time::Instant::now();
    let timeout = Duration::from_millis(context.budget_ms.clamp(0, 15_000) as u64);
    let contents = download_realtime(source, timeout).await;
    let download_ms = started.elapsed().as_millis();

    let worker = source.clone();
    let budget_ms = context.budget_ms;
    let result = tokio::task::spawn_blocking(move || {
        let mut state = worker.state.lock().unwrap();
        let result = compute(&worker, &mut state, contents, now, download_ms);
        for journey in &result.journeys {
            state.observed_network_refs.insert(journey.network_ref.clone());
        }
        let fingerprint = super::stop_areas::realtime_service_fingerprint(&worker, &mut state);
        let chunks: Vec<String> = result.journeys.chunks(JOURNEYS_CHUNK_SIZE).map(to_json).collect();
        (chunks, result.withdrawn, result.paths, fingerprint)
    })
    .await?;
    let (chunks, withdrawn, paths, fingerprint) = result;
    if started.elapsed().as_millis() as i64 > budget_ms {
        source.log.warn(&format!("Computation exceeded its {budget_ms}ms budget, skipped this cycle"), None);
        return Ok(());
    }
    if fingerprint != state.published_realtime_stop_areas {
        super::stop_areas::publish_stop_areas(&mut context.redis, &context.provider_id, source).await;
        state.published_realtime_stop_areas = fingerprint;
    }

    for chunk in chunks {
        redis::cmd("PUBLISH").arg("journeys").arg(chunk).query_async::<()>(&mut context.redis).await?;
    }
    if !withdrawn.is_empty() {
        redis::cmd("PUBLISH")
            .arg("journeys:withdrawn")
            .arg(to_json(&withdrawn))
            .query_async::<()>(&mut context.redis)
            .await?;
    }
    context.journey_paths.lock().await.publish(&mut context.redis, &paths, now_ms()).await?;
    refresh_line_path_ttls(source, context, state).await?;
    Ok(())
}

async fn publish_inventory(source: &Arc<Source>, context: &mut LoopContext, state: &mut LoopState) {
    let line_paths = source.state.lock().unwrap().line_paths.clone();
    let mut pipe = redis::pipe();
    for (reference, json) in &line_paths {
        pipe.cmd("SET").arg(reference).arg(json).arg("EX").arg(LINE_PATH_TTL_SECONDS).ignore();
    }
    let published = if line_paths.is_empty() { Ok(()) } else { pipe.query_async::<()>(&mut context.redis).await };
    match published {
        Ok(()) => state.last_line_path_ttl_refresh_at = now_ms(),
        Err(error) => {
            source.log.error("Failed to publish line paths", Some(&error));
            context.resync.request(source.id);
        }
    }
    super::data_sources::publish_data_sources(&mut context.redis, &context.provider_id, &context.sources, true).await;
    super::stop_areas::publish_stop_areas(&mut context.redis, &context.provider_id, source).await;
    state.last_stop_areas_publish_at = now_ms();
}

async fn refresh_line_path_ttls(
    source: &Source,
    context: &mut LoopContext,
    state: &mut LoopState,
) -> anyhow::Result<()> {
    let references: Vec<String> =
        source.state.lock().unwrap().line_paths.iter().map(|(reference, _)| reference.clone()).collect();
    if references.is_empty() || now_ms() - state.last_line_path_ttl_refresh_at < LINE_PATH_TTL_REFRESH_MS {
        return Ok(());
    }
    let mut pipe = redis::pipe();
    for reference in &references {
        pipe.cmd("EXPIRE").arg(reference).arg(LINE_PATH_TTL_SECONDS).ignore();
    }
    pipe.query_async::<()>(&mut context.redis).await?;
    state.last_line_path_ttl_refresh_at = now_ms();
    Ok(())
}
