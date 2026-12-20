mod json;
mod log;
mod page;
mod redis_client;
mod refs;
mod time;

use std::sync::OnceLock;
use std::time::Duration;

use anyhow::{Result, bail};
use jiff::Timestamp;
use jiff::tz::TimeZone;
use redis::aio::ConnectionManager;
use serde::Serialize;

const POLL_INTERVAL: Duration = Duration::from_secs(30);
const RETRY_INTERVAL: Duration = Duration::from_secs(5);

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PublishedLine {
    #[serde(rename = "ref")]
    reference: String,
    number: String,
    #[serde(rename = "type")]
    kind: &'static str,
    color: String,
    text_color: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PublishedPosition {
    latitude: f64,
    longitude: f64,
    at_stop: bool,
    #[serde(rename = "type")]
    kind: &'static str,
    recorded_at: String,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct VehicleJourney<'a> {
    id: String,
    line: PublishedLine,
    direction: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    destination: Option<String>,
    position: PublishedPosition,
    network_ref: &'a str,
    vehicle_ref: String,
    updated_at: String,
}

struct Config {
    flowly_id: String,
    network_ref: String,
    channel: String,
}

fn http() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder().user_agent("node").timeout(Duration::from_secs(30)).build().expect("http client")
    })
}

async fn fetch_page(flowly_id: &str) -> Result<String> {
    let response = http().get(format!("https://{flowly_id}.flowly.re/Portal/MapDevices.aspx")).send().await?;
    let status = response.status();
    if !status.is_success() {
        bail!("Failed to fetch vehicles from Flowly (HTTP {})", status.as_u16());
    }
    Ok(response.text().await?)
}

fn to_vehicle_journey<'a>(
    vehicle: page::Vehicle,
    network_ref: &'a str,
    recorded_at: &str,
    updated_at: &str,
) -> VehicleJourney<'a> {
    let line = vehicle.line.unwrap_or("?");
    let (color, text_color) = vehicle.colors.unwrap_or_else(|| ("FFFFFF".to_owned(), "000000".to_owned()));
    VehicleJourney {
        id: refs::vehicle_tracking_id(network_ref, None, vehicle.id),
        line: PublishedLine {
            reference: refs::line_ref(network_ref, line),
            number: line.to_owned(),
            kind: "BUS",
            color,
            text_color,
        },
        direction: if vehicle.outbound { "OUTBOUND" } else { "INBOUND" },
        destination: vehicle.destination,
        position: PublishedPosition {
            latitude: vehicle.latitude,
            longitude: vehicle.longitude,
            at_stop: false,
            kind: "GPS",
            recorded_at: recorded_at.to_owned(),
        },
        network_ref,
        vehicle_ref: refs::vehicle_ref(network_ref, None, vehicle.id),
        updated_at: updated_at.to_owned(),
    }
}

async fn cycle(config: &Config, zone: &TimeZone, redis: &mut ConnectionManager, log: &log::Logger) -> Duration {
    log.info("Fetching vehicles");
    let page = match fetch_page(&config.flowly_id).await {
        Ok(page) => page,
        Err(error) => {
            log.error("Failed to fetch vehicles", &error);
            return RETRY_INTERVAL;
        }
    };

    let now = Timestamp::now();
    let recorded_at = time::zoned_string(&now.to_zoned_datetime(zone.clone()));
    let updated_at = time::instant_string(now);
    let journeys: Vec<_> = page::parse(&page)
        .into_iter()
        .map(|vehicle| to_vehicle_journey(vehicle, &config.network_ref, &recorded_at, &updated_at))
        .collect();

    let published =
        redis::cmd("PUBLISH").arg(&config.channel).arg(json::to_json(&journeys)).query_async::<()>(redis).await;
    match published {
        Ok(()) => log.info(&format!("Published {} vehicle journeys", journeys.len())),
        Err(error) => log.error("Failed to publish vehicle journeys", &error.into()),
    }
    POLL_INTERVAL
}

#[tokio::main(flavor = "current_thread")]
async fn main() -> Result<()> {
    let mut args = std::env::args().skip(1);
    let (Some(flowly_id), Some(network_ref)) = (args.next(), args.next()) else {
        eprintln!("Usage: flowly-processor <flowly id> <network ref>");
        std::process::exit(1);
    };
    let config = Config {
        flowly_id,
        network_ref: refs::ref_part(&network_ref),
        channel: std::env::var("REDIS_CHANNEL").unwrap_or_else(|_| "journeys".to_owned()),
    };
    let log = log::Logger::new(&config.flowly_id);

    log.info("Connecting to Redis");
    let client = redis_client::client()?;
    let mut redis = redis_client::manager(&client).await?;
    log.info(&format!("Connected to Redis, publishing journeys to channel '{}'", config.channel));

    let zone = time::zone();
    loop {
        let delay = cycle(&config, &zone, &mut redis, &log).await;
        tokio::time::sleep(delay).await;
    }
}
