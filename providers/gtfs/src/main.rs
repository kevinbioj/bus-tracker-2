#![allow(clippy::type_complexity)]

mod alerts;
mod config;
mod data_sources;
mod departures;
mod equipments;
mod geometry;
mod health;
mod http;
mod journeys;
mod line_paths;
mod realtime;
mod redis_client;
mod source;
mod static_gtfs;
mod stop_areas;
#[cfg(test)]
mod tests;
mod util;

use std::sync::Arc;
use std::time::Duration;

use source::Source;
use util::log;

#[tokio::main(flavor = "multi_thread", worker_threads = 2)]
async fn main() -> anyhow::Result<()> {
    let id = std::env::args().nth(1).ok_or_else(|| anyhow::anyhow!("Please provide the configuration to load."))?;
    let Some(configuration) = config::load(&id) else {
        anyhow::bail!("Unknown configuration '{id}' (available: {}).", config::available().join(", "));
    };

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
            tokio::time::sleep(Duration::from_millis(util::time::millis_until_next_system_midnight())).await;
            log::provider().info("Scheduling journeys for the new day");
            for source in &midnight_sources {
                source.compute_next_journeys();
            }
        }
    });

    tokio::spawn(departures::serve::serve_stop_departures(
        client.clone(),
        redis.clone(),
        configuration.id.to_owned(),
        sources.clone(),
    ));
    tokio::spawn(departures::serve::serve_journey_calls(
        client.clone(),
        redis.clone(),
        configuration.id.to_owned(),
        sources.clone(),
    ));

    source::run::run_provider(configuration.id, sources, redis, configuration.compute_delay_ms).await;
    Ok(())
}
