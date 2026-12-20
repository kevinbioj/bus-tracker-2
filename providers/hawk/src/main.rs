mod api;
mod json;
mod log;
mod popup;
mod redis_client;
mod refs;
mod time;

use std::time::Duration;

use anyhow::{Context, Result};
use jiff::tz::TimeZone;
use jiff::{Timestamp, civil};
use redis::aio::ConnectionManager;
use serde::Serialize;

use api::Vehicle;
use popup::PopUp;

const POLL_INTERVAL: Duration = Duration::from_secs(30);
const RETRY_INTERVAL: Duration = Duration::from_secs(5);
const MAX_POSITION_AGE_MS: i64 = 10 * 60_000;

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PublishedLine {
    #[serde(rename = "ref")]
    reference: String,
    number: String,
    #[serde(rename = "type")]
    kind: &'static str,
    color: &'static str,
    text_color: &'static str,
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
    #[serde(skip_serializing_if = "Option::is_none")]
    destination: Option<&'a str>,
    position: PublishedPosition,
    network_ref: &'a str,
    #[serde(skip_serializing_if = "Option::is_none")]
    operator_ref: Option<&'a str>,
    vehicle_ref: String,
    updated_at: String,
}

struct Config {
    hawk_id: String,
    info_token: String,
    network_ref: String,
    operator_ref: Option<String>,
}

impl Config {
    fn from_env() -> Result<Config> {
        let (Ok(network_ref), Ok(hawk_id), Ok(info_token)) =
            (std::env::var("NETWORK_REF"), std::env::var("HAWK_ID"), std::env::var("INFO_TOKEN"))
        else {
            anyhow::bail!("NETWORK_REF, HAWK_ID and INFO_TOKEN environment variables must be defined");
        };
        Ok(Config {
            hawk_id,
            info_token,
            network_ref: refs::ref_part(&network_ref),
            operator_ref: std::env::var("OPERATOR_REF").ok().map(|operator_ref| refs::ref_part(&operator_ref)),
        })
    }
}

fn to_vehicle_journey<'a>(
    config: &'a Config,
    vehicle: &'a Vehicle,
    zone: &TimeZone,
    now: Timestamp,
    log: &log::Logger,
) -> Result<Option<VehicleJourney<'a>>> {
    let number = &vehicle.parc_number;
    let (line, destination, last_position_at) = match popup::parse(&vehicle.pop_up_text) {
        PopUp::Off => {
            log.info(&format!("{number} > OFF"));
            return Ok(None);
        }
        PopUp::OutOfService { status } => {
            log.info(&format!("{number} > OUT OF SERVICE ({})", status.unwrap_or("?")));
            return Ok(None);
        }
        PopUp::Unreadable { status } => {
            log.info(&format!("{number} > Failed to extract info ({})", status.unwrap_or("?")));
            return Ok(None);
        }
        PopUp::InService { line, destination, last_position_at } => (line, destination, last_position_at),
    };
    log.info(&format!(
        "{number} OK (LIGNE:{line} / DEST:{} / LAST POS.:{last_position_at})",
        destination.unwrap_or("?")
    ));

    let recorded_at = civil::DateTime::strptime("%d/%m/%Y %H:%M:%S", last_position_at)
        .map_err(anyhow::Error::from)
        .and_then(|datetime| time::localize(datetime, zone))
        .with_context(|| format!("Unreadable last position '{last_position_at}' for vehicle {number}"))?;
    if now.as_millisecond() - recorded_at.timestamp().as_millisecond() > MAX_POSITION_AGE_MS {
        return Ok(None);
    }

    let network_ref = config.network_ref.as_str();
    let operator_ref = config.operator_ref.as_deref();
    Ok(Some(VehicleJourney {
        id: refs::vehicle_tracking_id(network_ref, operator_ref, number),
        line: PublishedLine {
            reference: refs::line_ref(network_ref, line),
            number: line.to_owned(),
            kind: "BUS",
            color: "FFFFFF",
            text_color: "000000",
        },
        destination,
        position: PublishedPosition {
            latitude: vehicle.latitude,
            longitude: vehicle.longitude,
            at_stop: false,
            kind: "GPS",
            recorded_at: time::zoned_string(&recorded_at),
        },
        network_ref,
        operator_ref,
        vehicle_ref: refs::vehicle_ref(network_ref, operator_ref, number),
        updated_at: time::instant_string(now),
    }))
}

async fn cycle(config: &Config, zone: &TimeZone, redis: &mut ConnectionManager, log: &log::Logger) -> Duration {
    log.info("Fetching vehicles");
    let vehicles = match api::fetch_vehicles(&config.hawk_id, &config.info_token).await {
        Ok(vehicles) => vehicles,
        Err(error) => {
            log.error("Failed to fetch vehicles", &error);
            return RETRY_INTERVAL;
        }
    };

    let now = Timestamp::now();
    let mut journeys = Vec::with_capacity(vehicles.len());
    for vehicle in &vehicles {
        match to_vehicle_journey(config, vehicle, zone, now, log) {
            Ok(journey) => journeys.extend(journey),
            Err(error) => log.error("Failed to read vehicle", &error),
        }
    }

    let published = redis::cmd("PUBLISH").arg("journeys").arg(json::to_json(&journeys)).query_async::<()>(redis).await;
    match published {
        Ok(()) => log.info(&format!("Published {} vehicle journeys", journeys.len())),
        Err(error) => log.error("Failed to publish vehicle journeys", &error.into()),
    }
    POLL_INTERVAL
}

#[tokio::main(flavor = "current_thread")]
async fn main() -> Result<()> {
    let config = Config::from_env()?;
    let log = log::Logger::new(&config.hawk_id);

    log.info("Connecting to Redis");
    let client = redis_client::client()?;
    let mut redis = redis_client::manager(&client).await?;
    log.info("Connected to Redis, publishing journeys to channel 'journeys'");

    let zone = time::zone();
    loop {
        let delay = cycle(&config, &zone, &mut redis, &log).await;
        tokio::time::sleep(delay).await;
    }
}
