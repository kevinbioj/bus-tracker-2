mod api;
mod json;
mod log;
mod redis_client;
mod refs;
mod time;

use std::time::{Duration, Instant};

use anyhow::{Context, Result};
use jiff::tz::TimeZone;
use jiff::{Timestamp, ZonedDateTime};
use redis::aio::ConnectionManager;
use serde::Serialize;

use api::{Line, Vehicle};

const NETWORK_REF: &str = "RTM";
const POLL_INTERVAL: Duration = Duration::from_secs(5);
const LINES_REFRESH_INTERVAL: Duration = Duration::from_secs(3600);

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PublishedLine {
    #[serde(rename = "ref")]
    reference: String,
    number: String,
    #[serde(rename = "type")]
    kind: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    color: Option<String>,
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
struct VehicleJourney {
    id: String,
    line: PublishedLine,
    direction: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    destination: Option<String>,
    position: PublishedPosition,
    network_ref: &'static str,
    operator_ref: String,
    vehicle_ref: String,
    updated_at: String,
}

struct State {
    redis: ConnectionManager,
    zone: TimeZone,
    lines: Vec<Line>,
    lines_updated_at: Option<Instant>,
    last_update: Option<i64>,
}

fn line_type(mode: Option<&str>) -> &'static str {
    match mode {
        Some("Metro") => "SUBWAY",
        Some("Tramway") => "TRAMWAY",
        Some("Bus" | "DayEveningBus" | "EveningBus" | "SchoolBus" | "NightBus") => "BUS",
        Some("Ferry") => "FERRY",
        _ => "UNKNOWN",
    }
}

fn to_vehicle_journey(
    vehicle: &Vehicle,
    lines: &[Line],
    recorded_at: &str,
    updated_at: &str,
) -> Result<VehicleJourney> {
    let line_id = vehicle.line.split(':').nth(2).with_context(|| format!("Unexpected line id '{}'", vehicle.line))?;
    let mut id_parts = vehicle.id.split(':');
    let (Some(operator_ref), Some(vehicle_id)) = (id_parts.next(), id_parts.nth(1)) else {
        anyhow::bail!("Unexpected vehicle id '{}'", vehicle.id);
    };
    let vehicle_number = json::number_to_string(json::js_number(&vehicle_id.chars().skip(3).collect::<String>()));

    let line = lines.iter().find(|line| line.line_id == vehicle.line);
    let outbound = vehicle.direction == "1";

    Ok(VehicleJourney {
        id: refs::vehicle_tracking_id(NETWORK_REF, Some(operator_ref), vehicle_id),
        line: PublishedLine {
            reference: refs::line_ref(NETWORK_REF, line_id),
            number: line.map_or_else(|| "?".to_owned(), |line| line.line_number.clone()),
            kind: line_type(line.map(|line| line.mode.as_str())),
            color: line.map(|line| line.color.chars().skip(1).collect()),
            text_color: "FFFFFF",
        },
        direction: if outbound { "OUTBOUND" } else { "INBOUND" },
        destination: line
            .and_then(|line| line.line_name.split(" - ").nth(if outbound { 1 } else { 0 }))
            .map(str::to_owned),
        position: PublishedPosition {
            latitude: vehicle.latitude,
            longitude: vehicle.longitude,
            at_stop: false,
            kind: "GPS",
            recorded_at: recorded_at.to_owned(),
        },
        network_ref: NETWORK_REF,
        operator_ref: operator_ref.to_owned(),
        vehicle_ref: refs::vehicle_ref(NETWORK_REF, Some(operator_ref), &vehicle_number),
        updated_at: updated_at.to_owned(),
    })
}

fn recorded_at(current_update: i64, zone: &TimeZone) -> Result<ZonedDateTime> {
    let local = TimeZone::UTC.to_datetime(Timestamp::from_millisecond(current_update)?);
    time::localize(local, zone)
}

async fn publish(state: &mut State, recorded_at: &ZonedDateTime) -> Result<usize> {
    let ids: Vec<String> = state.lines.iter().map(|line| line.line_id.clone()).collect();
    let vehicles = api::get_vehicles(&ids).await?;

    let recorded_at_string = time::zoned_string(recorded_at);
    let updated_at = time::instant_string(recorded_at.timestamp());

    let journeys = vehicles
        .iter()
        .map(|vehicle| to_vehicle_journey(vehicle, &state.lines, &recorded_at_string, &updated_at))
        .collect::<Result<Vec<_>>>()?;

    redis::cmd("PUBLISH").arg("journeys").arg(json::to_json(&journeys)).query_async::<()>(&mut state.redis).await?;
    Ok(journeys.len())
}

async fn tick(state: &mut State) {
    let log = log::provider();

    if state.lines_updated_at.is_none_or(|updated_at| updated_at.elapsed() > LINES_REFRESH_INTERVAL) {
        log.info("Updating lines list");
        match api::get_lines().await {
            Ok(lines) => {
                state.lines = lines;
                state.lines_updated_at = Some(Instant::now());
                log.info(&format!("Updated list with {} lines", state.lines.len()));
            }
            Err(error) => {
                log.error("Failed to update lines list", &error);
                if state.lines.is_empty() {
                    return;
                }
            }
        }
    }

    let current_update = match api::get_last_update().await {
        Ok(current_update) => current_update,
        Err(error) => {
            log.error("Failed to fetch last update", &error);
            return;
        }
    };
    if state.last_update == Some(current_update) {
        return;
    }

    let started_at = Instant::now();
    let recorded_at = match recorded_at(current_update, &state.zone) {
        Ok(recorded_at) => recorded_at,
        Err(error) => {
            log.error("Failed to read last update", &error);
            return;
        }
    };
    log.info(&format!("New data recorded at {}, fetching vehicles list", recorded_at.strftime("%H:%M:%S")));
    match publish(state, &recorded_at).await {
        Ok(count) => {
            state.last_update = Some(current_update);
            log.info(&format!("Published {count} vehicles in {}ms", started_at.elapsed().as_millis()));
        }
        Err(error) => log.error("Failed to publish vehicles", &error),
    }
}

#[tokio::main(flavor = "current_thread")]
async fn main() -> Result<()> {
    log::provider().info("Connecting to Redis");
    let client = redis_client::client()?;
    let redis = redis_client::manager(&client).await?;
    log::provider().info("Connected to Redis, publishing journeys to channel 'journeys'");

    let mut state = State { redis, zone: time::zone(), lines: Vec::new(), lines_updated_at: None, last_update: None };
    loop {
        let started_at = Instant::now();
        tick(&mut state).await;
        tokio::time::sleep(POLL_INTERVAL.saturating_sub(started_at.elapsed())).await;
    }
}
