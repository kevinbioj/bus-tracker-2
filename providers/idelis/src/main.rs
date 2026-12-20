mod api;
mod json;
mod log;
mod redis_client;
mod refs;
mod time;

use std::time::{Duration, Instant};

use anyhow::Result;
use jiff::tz::TimeZone;
use jiff::{Span, civil};
use redis::aio::ConnectionManager;
use serde::Serialize;

use api::Vehicle;

const NETWORK_REF: &str = "IDELIS";
const LINE_INTERVAL: Duration = Duration::from_millis(1500);

struct Line {
    id: &'static str,
    name: &'static str,
    color: &'static str,
    text_color: &'static str,
}

const fn line(id: &'static str, name: &'static str, color: &'static str, text_color: &'static str) -> Line {
    Line { id, name, color, text_color }
}

const LINES: &[Line] = &[
    line("F", "F", "F18700", "FFFFFF"),
    line("T1", "T1", "E30613", "FFFFFF"),
    line("T2", "T2", "00943C", "FFFFFF"),
    line("T3", "T3", "4A5DA8", "FFFFFF"),
    line("T4", "T4", "FFCC00", "000000"),
    line("5", "5", "F193BD", "000000"),
    line("6", "6", "009BD9", "FFFFFF"),
    line("7", "7", "CF007F", "FFFFFF"),
    line("8", "8", "AFCA0B", "000000"),
    line("9", "9", "312783", "FFFFFF"),
    line("10", "10", "8EC89A", "000000"),
    line("11", "11", "9D9D9C", "000000"),
    line("12", "12", "884B2C", "FFFFFF"),
    line("13", "13", "F9B000", "000000"),
    line("14", "14", "7A2182", "FFFFFF"),
    line("16", "16", "008288", "FFFFFF"),
    line("17", "17", "ED694B", "FFFFFF"),
    line("A", "A", "E30613", "FFFFFF"),
    line("B", "B", "00943C", "FFFFFF"),
    line("C", "C", "4A5DA8", "FFFFFF"),
    line("D", "D", "FFCC00", "000000"),
    line("EMMA", "Emmaüs", "E44436", "FFFFFF"),
    line("COXI", "Coxitis", "F39200", "000000"),
];

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct PublishedLine {
    #[serde(rename = "ref")]
    reference: String,
    number: &'static str,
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
struct PublishedCall {
    stop_ref: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    stop_name: Option<String>,
    stop_order: usize,
    aimed_time: String,
    expected_time: String,
    call_status: &'static str,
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
    calls: Vec<PublishedCall>,
    network_ref: &'static str,
    vehicle_ref: String,
    updated_at: String,
}

fn to_vehicle_journey(vehicle: &Vehicle, line: &Line, zone: &TimeZone) -> Result<Option<VehicleJourney>> {
    if vehicle.latitude.is_empty() || vehicle.longitude.is_empty() || vehicle.delay.is_empty() {
        return Ok(None);
    }

    let recorded_at = time::localize(vehicle.recorded_at_time.parse::<civil::DateTime>()?, zone)?;
    let stops: Vec<_> = vehicle.ligne.shape.iter().filter(|item| item.kind == "stop").collect();
    let delay = vehicle.delay.parse::<Span>()?;

    let mut calls = Vec::with_capacity(vehicle.journey.len());
    for call in &vehicle.journey {
        let Some(stop_index) = stops.iter().position(|stop| stop.id == call.stop) else {
            continue;
        };
        let Some(time) = [&call.departure_time, &call.arrival_time].into_iter().flatten().find(|time| !time.is_empty())
        else {
            continue;
        };

        let expected_time = time::localize(time.parse::<civil::DateTime>()?, zone)?;
        let stop = stops[stop_index];
        calls.push(PublishedCall {
            stop_ref: stop.id.clone(),
            stop_name: stop.name.clone(),
            stop_order: stop_index + 1,
            aimed_time: time::zoned_string(&expected_time.checked_sub(delay)?),
            expected_time: time::zoned_string(&expected_time),
            call_status: "SCHEDULED",
        });
    }

    Ok(Some(VehicleJourney {
        id: refs::vehicle_tracking_id(NETWORK_REF, None, &vehicle.vehicle),
        line: PublishedLine {
            reference: refs::line_ref(NETWORK_REF, line.id),
            number: line.name,
            kind: "BUS",
            color: line.color,
            text_color: line.text_color,
        },
        direction: if vehicle.ligne.direction == 0 { "OUTBOUND" } else { "INBOUND" },
        destination: stops.iter().find(|stop| stop.id == vehicle.ligne.arrivee).and_then(|stop| stop.name.clone()),
        position: PublishedPosition {
            latitude: json::js_number(&vehicle.latitude),
            longitude: json::js_number(&vehicle.longitude),
            at_stop: false,
            kind: "GPS",
            recorded_at: time::zoned_string(&recorded_at),
        },
        calls,
        network_ref: NETWORK_REF,
        vehicle_ref: refs::vehicle_ref(NETWORK_REF, None, &vehicle.vehicle),
        updated_at: time::instant_string(recorded_at.timestamp()),
    }))
}

async fn publish_line(line: &Line, zone: &TimeZone, redis: &mut ConnectionManager) -> Result<usize> {
    let vehicles = api::fetch_vehicles(line.id).await?;
    let mut journeys = Vec::with_capacity(vehicles.len());
    for vehicle in &vehicles {
        journeys.extend(to_vehicle_journey(vehicle, line, zone)?);
    }
    redis::cmd("PUBLISH").arg("journeys").arg(json::to_json(&journeys)).query_async::<()>(redis).await?;
    Ok(journeys.len())
}

#[tokio::main(flavor = "current_thread")]
async fn main() -> Result<()> {
    let line_ids: Vec<&str> = LINES.iter().map(|line| line.id).collect();
    log::align_scopes(&line_ids);

    log::provider().info("Connecting to Redis");
    let client = redis_client::client()?;
    let mut redis = redis_client::manager(&client).await?;
    log::provider().info("Connected to Redis, publishing journeys to channel 'journeys'");

    let zone = time::zone();
    loop {
        for line in LINES {
            let log = log::Logger::new(line.id);
            let started_at = Instant::now();
            match publish_line(line, &zone, &mut redis).await {
                Ok(count) => {
                    log.info(&format!("Published {count} vehicle journeys in {}ms", started_at.elapsed().as_millis()))
                }
                Err(error) => log.error("Failed to publish vehicle journeys", &error),
            }
            tokio::time::sleep(LINE_INTERVAL).await;
        }
    }
}
