use std::sync::OnceLock;
use std::time::Duration;

use anyhow::{Result, bail};
use base64::Engine;
use serde::Deserialize;
use serde::de::DeserializeOwned;

const LINES_ENDPOINT: &str = "aHR0cHM6Ly9jYXJ0ZS1pbnRlcmFjdGl2ZS5ydG0uZnIvY29udGVudC9MaW5lcy5qc29u";
const VEHICLES_ENDPOINT: &str = "aHR0cHM6Ly9jYXJ0ZS1pbnRlcmFjdGl2ZS5ydG0uZnIvV1Mvc2lyaS9WZWhpY2xlcw==";
const MAX_SAFE_INTEGER: i64 = (1 << 53) - 1;

#[derive(Deserialize)]
#[serde(rename_all = "PascalCase")]
pub struct Line {
    pub line_number: String,
    pub line_name: String,
    pub line_id: String,
    pub color: String,
    pub mode: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "PascalCase")]
pub struct Vehicle {
    pub id: String,
    pub line: String,
    pub direction: String,
    pub latitude: f64,
    pub longitude: f64,
}

#[derive(Deserialize)]
struct LinesResponse {
    data: Vec<Line>,
}

fn decode(endpoint: &str) -> String {
    let bytes = base64::engine::general_purpose::STANDARD.decode(endpoint).expect("valid endpoint");
    String::from_utf8(bytes).expect("utf-8 endpoint")
}

fn http() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder().user_agent("node").timeout(Duration::from_secs(10)).build().expect("http client")
    })
}

fn now_ms() -> i64 {
    jiff::Timestamp::now().as_millisecond()
}

async fn get<T: DeserializeOwned>(url: String, what: &str) -> Result<T> {
    let response = http().get(url).send().await?;
    let status = response.status();
    if !status.is_success() {
        bail!("Failed to fetch {what} from API (HTTP {})", status.as_u16());
    }
    Ok(serde_json::from_slice(&response.bytes().await?)?)
}

pub async fn get_lines() -> Result<Vec<Line>> {
    let response: LinesResponse = get(format!("{}?d={}", decode(LINES_ENDPOINT), now_ms()), "lines").await?;
    Ok(response.data)
}

pub async fn get_last_update() -> Result<i64> {
    let value: serde_json::Value =
        get(format!("{}/LastUpdate?d={}", decode(VEHICLES_ENDPOINT), now_ms()), "last update").await?;
    match value.as_i64() {
        Some(last_update) if last_update.abs() <= MAX_SAFE_INTEGER => Ok(last_update),
        _ => bail!("Unexpected last update value: {value}"),
    }
}

pub async fn get_vehicles(lines: &[String]) -> Result<Vec<Vehicle>> {
    get(format!("{}?lines={}&d={}", decode(VEHICLES_ENDPOINT), lines.join(";"), now_ms()), "vehicles").await
}
