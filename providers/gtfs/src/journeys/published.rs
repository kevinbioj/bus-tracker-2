use redis::aio::ConnectionManager;
use serde::Serialize;

use crate::journeys::journey::PublishedPosition;
use crate::util::json::to_json;

const CHUNK_SIZE: usize = 500;

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct PublishedLine {
    #[serde(rename = "ref")]
    pub reference: String,
    pub number: String,
    #[serde(rename = "type")]
    pub kind: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub color: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub text_color: Option<String>,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct PublishedCall {
    pub aimed_time: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub expected_time: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub aimed_arrival_time: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub expected_arrival_time: Option<String>,
    pub stop_ref: String,
    pub stop_name: String,
    pub stop_order: u32,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub distance_traveled: Option<f64>,
    pub latitude: f64,
    pub longitude: f64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub platform_name: Option<String>,
    pub call_status: &'static str,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub temporary: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub relocated: Option<bool>,
    pub flags: Vec<&'static str>,
}

#[derive(Serialize, Clone, Debug)]
#[serde(rename_all = "camelCase")]
pub struct VehicleJourney {
    pub id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub line: Option<PublishedLine>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub direction: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub calls: Option<Vec<PublishedCall>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub destination: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mission_code: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub voiture_number: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub wheelchair_accessible: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub bikes_allowed: Option<bool>,
    pub position: PublishedPosition,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub path_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub cancelled_path_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub is_added: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub occupancy: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub journey_ref: Option<String>,
    pub network_ref: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub operator_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub vehicle_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub has_real_vehicle: Option<bool>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub service_date: Option<String>,
    pub updated_at: String,
}

pub fn direction_of(direction: Option<u32>) -> Option<&'static str> {
    match direction {
        Some(0) => Some("OUTBOUND"),
        Some(1) => Some("INBOUND"),
        _ => None,
    }
}

pub fn serialize(journeys: &[VehicleJourney]) -> Vec<String> {
    journeys.chunks(CHUNK_SIZE).map(to_json).collect()
}

pub async fn publish(
    redis: &mut ConnectionManager,
    chunks: Vec<String>,
    withdrawn: &[String],
) -> redis::RedisResult<()> {
    for chunk in chunks {
        redis::cmd("PUBLISH").arg("journeys").arg(chunk).query_async::<()>(redis).await?;
    }
    if !withdrawn.is_empty() {
        redis::cmd("PUBLISH").arg("journeys:withdrawn").arg(to_json(withdrawn)).query_async::<()>(redis).await?;
    }
    Ok(())
}
