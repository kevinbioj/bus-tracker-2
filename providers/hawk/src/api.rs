use std::sync::OnceLock;
use std::time::Duration;

use anyhow::{Result, bail};
use serde::{Deserialize, Deserializer};

use crate::json;

#[derive(Deserialize)]
#[serde(untagged)]
enum Scalar {
    Text(String),
    Number(f64),
    Bool(bool),
    Null,
}

fn js_string<'de, D: Deserializer<'de>>(deserializer: D) -> Result<String, D::Error> {
    Ok(match Scalar::deserialize(deserializer)? {
        Scalar::Text(text) => text,
        Scalar::Number(number) => json::number_to_string(number),
        Scalar::Bool(value) => value.to_string(),
        Scalar::Null => "null".to_owned(),
    })
}

fn js_number<'de, D: Deserializer<'de>>(deserializer: D) -> Result<f64, D::Error> {
    Ok(match Scalar::deserialize(deserializer)? {
        Scalar::Text(text) => json::js_number(&text),
        Scalar::Number(number) => number,
        Scalar::Bool(value) => f64::from(u8::from(value)),
        Scalar::Null => 0.0,
    })
}

#[derive(Deserialize)]
#[serde(rename_all = "PascalCase")]
pub struct Vehicle {
    #[serde(deserialize_with = "js_string")]
    pub parc_number: String,
    #[serde(deserialize_with = "js_number")]
    pub latitude: f64,
    #[serde(deserialize_with = "js_number")]
    pub longitude: f64,
    pub pop_up_text: String,
}

fn http() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder().user_agent("node").timeout(Duration::from_secs(30)).build().expect("http client")
    })
}

pub async fn fetch_vehicles(hawk_id: &str, info_token: &str) -> Result<Vec<Vehicle>> {
    let url = format!(
        "https://hawk.hanoverdisplays.com/{hawk_id}/api/vehicles/poi?info={info_token}&isSAEIVMode=true&culture=fr-FR&hasOperator=false&hasTransporter=false&isUsingMetricSystem=true&hasCapacity=false&userId=1&driverInfo=1&ShowAssignedOnly=false&assignment_state_exists=false&vehicle_phone_number_exists=true"
    );
    let response = http().get(url).send().await?;
    let status = response.status();
    if !status.is_success() {
        bail!("Failed to fetch data from Hawk (HTTP {})", status.as_u16());
    }
    Ok(serde_json::from_slice(&response.bytes().await?)?)
}
