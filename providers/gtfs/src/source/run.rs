use std::collections::HashSet;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use redis::aio::ConnectionManager;
use tokio::sync::{Mutex as AsyncMutex, Semaphore};

use crate::alerts::AlertPublisher;
use crate::data_sources::DataSourcesPublisher;
use crate::equipments::EquipmentPublisher;
use crate::journeys::compute::compute;
use crate::journeys::paths::JourneyPathPublisher;
use crate::journeys::published;
use crate::line_paths::LinePathPublisher;
use crate::realtime::feeds::{self, FeedCache};
use crate::source::Source;
use crate::stop_areas::{StopAreaPublisher, realtime_service_fingerprint};
use crate::util::time::now_ms;

const UPDATE_INTERVAL_MS: i64 = 600_000;
const FAILED_RESOURCE_CHECK_MS: i64 = 900_000;
const SWEEP_INTERVAL_MS: i64 = 300_000;
const MIN_WAIT_MS: i64 = 5_000;
const MAX_WAIT_MS: i64 = 120_000;
const COMPUTE_BUDGET_MS: i64 = 20_000;
const DOWNLOAD_TIMEOUT: Duration = Duration::from_secs(15);
const COMPUTE_CONCURRENCY: usize = 6;
const RESOURCE_IMPORT_CONCURRENCY: usize = 2;
const STUCK_SOURCE_ITERATION: Duration = Duration::from_secs(60);

struct Provider {
    id: String,
    sources: Vec<Arc<Source>>,
    compute_delay_ms: i64,
    compute_limit: Arc<Semaphore>,
    resource_limit: Semaphore,
    update_limit: Semaphore,
    journey_paths: AsyncMutex<JourneyPathPublisher>,
    data_sources: DataSourcesPublisher,
    resync: Mutex<HashSet<&'static str>>,
}

impl Provider {
    async fn on_connection_lost(&self) {
        self.journey_paths.lock().await.reset();
        self.resync.lock().unwrap().extend(self.sources.iter().map(|source| source.id));
    }

    fn request_resync(&self, source: &Source) {
        self.resync.lock().unwrap().insert(source.id);
    }

    fn take_resync(&self, source: &Source) -> bool {
        self.resync.lock().unwrap().remove(source.id)
    }
}

pub async fn run_provider(id: &str, sources: Vec<Arc<Source>>, redis: ConnectionManager, compute_delay_ms: u64) {
    let provider = Arc::new(Provider {
        id: id.to_owned(),
        data_sources: DataSourcesPublisher::new(id, sources.clone()),
        sources,
        compute_delay_ms: compute_delay_ms as i64,
        compute_limit: Arc::new(Semaphore::new(COMPUTE_CONCURRENCY)),
        resource_limit: Semaphore::new(RESOURCE_IMPORT_CONCURRENCY),
        update_limit: Semaphore::new(1),
        journey_paths: AsyncMutex::new(JourneyPathPublisher::default()),
        resync: Mutex::new(HashSet::new()),
    });
    let loops: Vec<_> = provider
        .sources
        .iter()
        .map(|source| tokio::spawn(run_source(provider.clone(), source.clone(), redis.clone())))
        .collect();
    for handle in loops {
        handle.await.unwrap();
    }
}

struct SourceLoop {
    provider: Arc<Provider>,
    source: Arc<Source>,
    redis: ConnectionManager,
    next_update_at: i64,
    last_sweep_at: i64,
    feeds: FeedCache,
    line_paths: LinePathPublisher,
    stop_areas: StopAreaPublisher,
    alerts: AlertPublisher,
    equipments: EquipmentPublisher,
}

async fn run_source(provider: Arc<Provider>, source: Arc<Source>, redis: ConnectionManager) {
    let now = now_ms();
    let mut runner = SourceLoop {
        provider,
        source,
        redis,
        next_update_at: now + UPDATE_INTERVAL_MS,
        last_sweep_at: now,
        feeds: FeedCache::default(),
        line_paths: LinePathPublisher::default(),
        stop_areas: StopAreaPublisher::default(),
        alerts: AlertPublisher::default(),
        equipments: EquipmentPublisher::default(),
    };
    runner.run().await;
}

fn is_connection_error(error: &redis::RedisError) -> bool {
    error.is_io_error() || error.is_connection_dropped() || error.is_connection_refusal() || error.is_timeout()
}

impl SourceLoop {
    async fn run(&mut self) {
        let imported = {
            let _permit = self.provider.resource_limit.acquire().await.unwrap();
            self.source.import_gtfs(false, false).await
        };
        match self.after_import(imported) {
            Ok(true) => self.publish_inventory().await,
            Ok(false) => {}
            Err(error) => self.source.log.error("GTFS import failed", Some(&error)),
        }

        loop {
            if let Err(error) = self.refresh_resource().await {
                self.source.log.error("GTFS update failed", Some(&error));
            }

            let loaded = self.source.state.lock().unwrap().gtfs.is_some();
            if loaded && now_ms() - self.last_sweep_at > SWEEP_INTERVAL_MS {
                self.source.sweep_journeys();
                self.last_sweep_at = now_ms();
            }
            if !loaded {
                self.provider.data_sources.publish(&mut self.redis, false).await;
                tokio::time::sleep(Duration::from_millis(self.provider.compute_delay_ms as u64)).await;
                continue;
            }

            let started = now_ms();
            {
                let _permit = self.provider.compute_limit.clone().acquire_owned().await.unwrap();
                if tokio::time::timeout(STUCK_SOURCE_ITERATION, self.iterate()).await.is_err() {
                    self.source.log.error(
                        &format!(
                            "Cycle stuck for over {}ms, restarting the provider",
                            STUCK_SOURCE_ITERATION.as_millis()
                        ),
                        None,
                    );
                    std::process::exit(1);
                }
            }
            self.equipments.publish(&mut self.redis, &self.source).await;
            let duration = now_ms() - started;
            let wait = (self.provider.compute_delay_ms - duration).clamp(MIN_WAIT_MS, MAX_WAIT_MS);
            tokio::time::sleep(Duration::from_millis(wait as u64)).await;
        }
    }

    fn after_import(&mut self, result: anyhow::Result<bool>) -> anyhow::Result<bool> {
        let now = now_ms();
        let mut state = self.source.state.lock().unwrap();
        if result.is_err() || state.failed_resource.is_some() {
            self.next_update_at = now + FAILED_RESOURCE_CHECK_MS;
            state.static_failing_since.get_or_insert(now);
        } else {
            state.static_failing_since = None;
        }
        result
    }

    async fn refresh_resource(&mut self) -> anyhow::Result<()> {
        if now_ms() < self.next_update_at {
            return Ok(());
        }
        self.next_update_at = now_ms() + UPDATE_INTERVAL_MS;
        let result = {
            let _update = self.provider.update_limit.acquire().await.unwrap();
            let _resource = self.provider.resource_limit.acquire().await.unwrap();
            self.source.update_gtfs().await
        };
        if self.after_import(result)? {
            self.publish_inventory().await;
        }
        Ok(())
    }

    async fn iterate(&mut self) {
        if self.provider.take_resync(&self.source) {
            self.alerts.reset();
            self.equipments.reset();
            self.publish_inventory().await;
        }
        if let Err(error) = self.compute_and_publish().await {
            if error.downcast_ref::<redis::RedisError>().is_some_and(is_connection_error) {
                self.provider.on_connection_lost().await;
            }
            self.source.log.error("Cycle failed", Some(&error));
        }
        self.provider.data_sources.publish(&mut self.redis, false).await;
        self.alerts.publish(&mut self.redis, &self.provider.id, &self.source).await;
    }

    async fn compute_and_publish(&mut self) -> anyhow::Result<()> {
        let now = now_ms();
        let started = std::time::Instant::now();
        let gtfs = self.source.state.lock().unwrap().gtfs.as_ref().map(|gtfs| gtfs.st.clone());
        let options = &self.source.options;
        let contents =
            feeds::download(options, gtfs.as_deref(), &mut self.feeds, &self.source.log, DOWNLOAD_TIMEOUT).await;
        let download_ms = started.elapsed().as_millis();
        {
            let mut state = self.source.state.lock().unwrap();
            for (href, reading) in &contents.readings {
                state.feed_healths.record(href, *reading, now);
            }
        }

        let worker = self.source.clone();
        let (chunks, withdrawn, paths, fingerprint) = tokio::task::spawn_blocking(move || {
            let mut state = worker.state.lock().unwrap();
            let result = compute(&worker, &mut state, contents, now, download_ms);
            let fingerprint = realtime_service_fingerprint(&worker, &mut state);
            (published::serialize(&result.journeys), result.withdrawn, result.paths, fingerprint)
        })
        .await?;
        if started.elapsed().as_millis() as i64 > COMPUTE_BUDGET_MS {
            self.source
                .log
                .warn(&format!("Computation exceeded its {COMPUTE_BUDGET_MS}ms budget, skipped this cycle"), None);
            return Ok(());
        }
        self.stop_areas.refresh(&mut self.redis, &self.provider.id, &self.source, fingerprint).await;
        published::publish(&mut self.redis, chunks, &withdrawn).await?;
        self.provider.journey_paths.lock().await.publish(&mut self.redis, &paths, now_ms()).await?;
        self.line_paths.refresh_ttls(&mut self.redis).await?;
        Ok(())
    }

    async fn publish_inventory(&mut self) {
        if let Err(error) = self.line_paths.publish(&mut self.redis, &self.source).await {
            self.source.log.error("Failed to publish line paths", Some(&error));
            self.provider.request_resync(&self.source);
        }
        self.provider.data_sources.publish(&mut self.redis, true).await;
        self.stop_areas.publish(&mut self.redis, &self.provider.id, &self.source).await;
    }
}
