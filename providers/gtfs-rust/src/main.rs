#![allow(clippy::type_complexity)]

mod config;
mod download;
mod import;
mod jobs;
mod model;
mod redis_client;
mod source;
#[cfg(test)]
mod tests;
mod util;

use std::sync::Arc;
use std::time::Duration;

use tokio::sync::{Mutex as AsyncMutex, Semaphore};

use jobs::journey_paths::JourneyPathPublisher;
use jobs::source_loop::{LoopContext, run_source_loop};
use source::Source;
use util::log;

const DEFAULT_SOURCE_COMPUTE_BUDGET_MS: u64 = 20_000;
const RESOURCE_IMPORT_CONCURRENCY: usize = 2;

fn configuration_id(argument: &str) -> String {
    let file_name = argument.rsplit(['/', '\\']).next().unwrap_or(argument);
    file_name.trim_end_matches(".mjs").trim_end_matches(".js").to_owned()
}

fn millis_until_next_local_midnight() -> u64 {
    let zone = jiff::tz::TimeZone::system();
    let now = jiff::Timestamp::now();
    let tomorrow = zone.to_datetime(now).date().tomorrow().unwrap();
    let midnight = zone
        .to_ambiguous_timestamp(tomorrow.at(0, 0, 0, 0))
        .compatible()
        .map(|timestamp| timestamp.as_millisecond())
        .unwrap_or_else(|_| now.as_millisecond() + 86_400_000);
    (midnight - now.as_millisecond()).max(1_000) as u64
}

#[tokio::main(flavor = "multi_thread", worker_threads = 2)]
async fn main() -> anyhow::Result<()> {
    let argument = std::env::args()
        .skip(1)
        .find(|argument| !argument.starts_with("--"))
        .ok_or_else(|| anyhow::anyhow!("Please provide the configuration to load."))?;
    let id = configuration_id(&argument);
    let Some(configuration) = config::load(&id) else {
        anyhow::bail!("Unknown configuration '{id}' (available: {}).", config::available().join(", "));
    };

    if std::env::args().any(|argument| argument == "--describe") {
        println!("{}", config::describe(&configuration));
        return Ok(());
    }

    let source_ids: Vec<&str> = configuration.sources.iter().map(|source| source.id).collect();
    log::align_scopes(&source_ids);
    log::provider().info(&format!("Loaded configuration '{}'", configuration.id));

    let sources: Vec<Arc<Source>> = configuration
        .sources
        .into_iter()
        .map(|options| {
            let source = Arc::new(Source::new(options));
            let count = source.options.realtime_resources.len();
            source.log.info(&format!("Configured with {count} real-time feed{}", if count == 1 { "" } else { "s" }));
            source
        })
        .collect();

    log::provider().info("Connecting to Redis");
    let client = redis_client::client()?;
    let redis = redis_client::manager(&client).await?;
    log::provider().info("Connected to Redis, publishing journeys to channel 'journeys'");

    let midnight_sources = sources.clone();
    tokio::spawn(async move {
        loop {
            tokio::time::sleep(Duration::from_millis(millis_until_next_local_midnight())).await;
            log::provider().info("Scheduling journeys for the new day");
            for source in &midnight_sources {
                source.compute_next_journeys();
            }
        }
    });

    tokio::spawn(jobs::serve::serve_stop_departures(
        client.clone(),
        redis.clone(),
        configuration.id.to_owned(),
        sources.clone(),
    ));
    tokio::spawn(jobs::serve::serve_journey_calls(
        client.clone(),
        redis.clone(),
        configuration.id.to_owned(),
        sources.clone(),
    ));

    let compute_limit = Arc::new(Semaphore::new(configuration.compute_concurrency));
    let resource_limit = Arc::new(Semaphore::new(RESOURCE_IMPORT_CONCURRENCY));
    let update_limit = Arc::new(Semaphore::new(1));
    let journey_paths = Arc::new(AsyncMutex::new(JourneyPathPublisher::new(900, 300_000)));
    let resync = Arc::new(jobs::source_loop::Resync::default());

    let loops: Vec<_> = sources
        .iter()
        .map(|source| {
            tokio::spawn(run_source_loop(
                source.clone(),
                LoopContext {
                    provider_id: configuration.id.to_owned(),
                    sources: sources.clone(),
                    redis: redis.clone(),
                    compute_delay_ms: configuration.compute_delay_ms as i64,
                    budget_ms: configuration.compute_timeout_ms.unwrap_or(DEFAULT_SOURCE_COMPUTE_BUDGET_MS) as i64,
                    compute_limit: compute_limit.clone(),
                    resource_limit: resource_limit.clone(),
                    update_limit: update_limit.clone(),
                    journey_paths: journey_paths.clone(),
                    resync: resync.clone(),
                },
            ))
        })
        .collect();
    for handle in loops {
        handle.await?;
    }
    Ok(())
}
