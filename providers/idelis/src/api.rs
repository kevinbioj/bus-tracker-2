use std::collections::BTreeMap;
use std::sync::OnceLock;
use std::time::Duration;

use anyhow::{Result, bail};
use base64::Engine;
use serde::Deserialize;

const VEHICLES_ENDPOINT: &str = "aHR0cHM6Ly9pZGVsaXZlLmlkZWxpcy5mci9zaXJpL1ZlaGljbGVNb25pdG9yaW5nLw==";
const REFERER: &str = "aHR0cHM6Ly9pZGVsaXZlLmlkZWxpcy5mci8/dG9rZW49ZW1wdHk=";

#[derive(Deserialize)]
pub struct Vehicle {
    pub vehicle: String,
    pub ligne: Ligne,
    pub latitude: String,
    pub longitude: String,
    #[serde(rename = "RecordedAtTime")]
    pub recorded_at_time: String,
    #[serde(rename = "Delay")]
    pub delay: String,
    pub journey: Vec<JourneyCall>,
}

#[derive(Deserialize)]
pub struct Ligne {
    pub direction: i64,
    pub shape: Vec<ShapeItem>,
    pub arrivee: String,
}

#[derive(Deserialize)]
pub struct ShapeItem {
    pub id: String,
    pub name: Option<String>,
    #[serde(rename = "type")]
    pub kind: String,
}

#[derive(Deserialize)]
pub struct JourneyCall {
    pub stop: String,
    #[serde(rename = "DepartureTime", default)]
    pub departure_time: Option<String>,
    #[serde(rename = "ArrivalTime", default)]
    pub arrival_time: Option<String>,
}

#[derive(Deserialize)]
#[serde(untagged)]
enum Vehicles {
    Map(BTreeMap<String, Vehicle>),
    List(Vec<Vehicle>),
}

#[derive(Deserialize)]
struct Response {
    vehicules: Vehicles,
}

fn decode(value: &str) -> String {
    let bytes = base64::engine::general_purpose::STANDARD.decode(value).expect("valid base64");
    String::from_utf8(bytes).expect("utf-8")
}

fn http() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder().user_agent("node").timeout(Duration::from_secs(10)).build().expect("http client")
    })
}

pub async fn fetch_vehicles(line_id: &str) -> Result<Vec<Vehicle>> {
    let response = http()
        .get(format!("{}?ligne={line_id}", decode(VEHICLES_ENDPOINT)))
        .header("Referer", decode(REFERER))
        .send()
        .await?;
    let status = response.status();
    if !status.is_success() {
        bail!("Failed to fetch data from Idelis API (HTTP {})", status.as_u16());
    }
    let response: Response = serde_json::from_slice(&response.bytes().await?)?;
    Ok(match response.vehicules {
        Vehicles::Map(vehicles) => vehicles.into_values().collect(),
        Vehicles::List(vehicles) => vehicles,
    })
}
