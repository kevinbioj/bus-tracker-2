use std::sync::Arc;
use std::time::Duration;

use futures_util::StreamExt;
use indexmap::IndexMap;
use redis::aio::ConnectionManager;
use serde::{Deserialize, Serialize};
use tokio::sync::mpsc;

use crate::config::PassedCallDetection;
use crate::departures::{DepartureQuery, ExcludedJourney, JourneyCallsReplyCall, StopDeparture};
use crate::source::Source;
use crate::static_gtfs::fares::JourneyFares;
use crate::util::js::ref_part;
use crate::util::json::to_json;
use crate::util::log;
use crate::util::refs::local_id_of;
use crate::util::time::now_ms;

const MAX_PENDING_STOP_REQUESTS: usize = 100;
const DEFAULT_STOP_REQUEST_TTL_MS: f64 = 2_000.0;
const MAX_PENDING_CALLS_REQUESTS: usize = 50;
const DEFAULT_CALLS_REQUEST_TTL_MS: f64 = 10_000.0;

async fn subscribe(client: redis::Client, channel: String, sender: mpsc::UnboundedSender<String>) {
    let mut delay = Duration::from_millis(100);
    loop {
        match client.get_async_pubsub().await {
            Ok(mut pubsub) => match pubsub.subscribe(&channel).await {
                Ok(()) => {
                    delay = Duration::from_millis(100);
                    let mut stream = pubsub.into_on_message();
                    while let Some(message) = stream.next().await {
                        if let Ok(payload) = message.get_payload::<String>()
                            && sender.send(payload).is_err()
                        {
                            return;
                        }
                    }
                    log::provider().warn(&format!("Subscription to '{channel}' ended, reconnecting"), None);
                }
                Err(error) => log::provider().error(&format!("Failed to subscribe to '{channel}'"), Some(&error)),
            },
            Err(error) => log::provider().error("Redis is unavailable for subscriptions", Some(&error)),
        }
        tokio::time::sleep(delay).await;
        delay = (delay * 2).min(Duration::from_secs(5));
    }
}

#[derive(Deserialize, Clone)]
#[serde(rename_all = "camelCase")]
struct StopDeparturesRequest {
    request_id: String,
    stop_area_ref: String,
    source_id: Option<String>,
    stop_ref: Option<String>,
    line_refs: Option<Vec<String>>,
    direction: Option<String>,
    expires_at: Option<f64>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct StopDeparturesReply<'a> {
    request_id: &'a str,
    stop_area_ref: &'a str,
    departures: &'a [StopDeparture],
    #[serde(skip_serializing_if = "Option::is_none")]
    excluded_journeys: Option<&'a [ExcludedJourney]>,
    passed_call_detection: PassedCallDetection,
}

struct PendingStopRequest {
    request: StopDeparturesRequest,
    request_ids: Vec<String>,
    expires_at: f64,
}

fn locate_stop_area<'a>(
    sources: &'a [Arc<Source>],
    stop_area_ref: &str,
    source_id: Option<&str>,
) -> Option<(&'a Arc<Source>, String)> {
    let ref_part_id = local_id_of(stop_area_ref, "StopArea")?;
    for source in sources.iter().filter(|source| source_id.is_none_or(|id| id == source.id)) {
        let state = source.state.lock().unwrap();
        let Some(gtfs) = state.gtfs.as_ref() else {
            continue;
        };
        if let Some(area) = state.realtime_stop_areas.keys().find(|id| ref_part(id) == ref_part_id) {
            return Some((source, area.to_string()));
        }
        if let Some(area) = gtfs.st.stop_areas.keys().find(|id| ref_part(id) == ref_part_id) {
            return Some((source, area.to_string()));
        }
    }
    None
}

pub async fn serve_stop_departures(
    client: redis::Client,
    mut redis: ConnectionManager,
    provider_id: String,
    sources: Vec<Arc<Source>>,
) {
    let (sender, mut receiver) = mpsc::unbounded_channel::<String>();
    tokio::spawn(subscribe(client, format!("stop-departures:request:{provider_id}"), sender));
    log::provider().info("Serving stop departures requests");

    let mut pending: IndexMap<String, PendingStopRequest> = IndexMap::new();
    let mut dropped = 0usize;
    let accept = |message: String, pending: &mut IndexMap<String, PendingStopRequest>, dropped: &mut usize| {
        let request: StopDeparturesRequest = match serde_json::from_str(&message) {
            Ok(request) => request,
            Err(_) => {
                let preview: String = message.chars().take(200).collect();
                log::provider().warn(&format!("Rejected a malformed stop departures request: {preview}"), None);
                return;
            }
        };
        if request.direction.as_deref().is_some_and(|direction| direction != "departures" && direction != "arrivals") {
            return;
        }
        let key = to_json(&(
            &request.stop_area_ref,
            &request.source_id,
            &request.stop_ref,
            &request.line_refs,
            &request.direction,
        ));
        let expires_at = request.expires_at.unwrap_or(now_ms() as f64 + DEFAULT_STOP_REQUEST_TTL_MS);
        if let Some(existing) = pending.get_mut(&key) {
            existing.request_ids.push(request.request_id.clone());
            existing.expires_at = existing.expires_at.max(expires_at);
        } else if pending.len() >= MAX_PENDING_STOP_REQUESTS {
            *dropped += 1;
        } else {
            let request_ids = vec![request.request_id.clone()];
            pending.insert(key, PendingStopRequest { request, request_ids, expires_at });
        }
    };

    loop {
        if pending.is_empty() {
            if dropped > 0 {
                log::provider().warn(&format!("Dropped {dropped} stop departures requests: too many pending"), None);
                dropped = 0;
            }
            match receiver.recv().await {
                Some(message) => accept(message, &mut pending, &mut dropped),
                None => return,
            }
        }
        while let Ok(message) = receiver.try_recv() {
            accept(message, &mut pending, &mut dropped);
        }
        let Some((_, entry)) = pending.shift_remove_index(0) else {
            continue;
        };
        if entry.expires_at <= now_ms() as f64 {
            continue;
        }
        let request = &entry.request;
        let Some((source, area_id)) = locate_stop_area(&sources, &request.stop_area_ref, request.source_id.as_deref())
        else {
            continue;
        };
        let (departures, excluded) = {
            let query = DepartureQuery {
                stop_ref: request.stop_ref.as_deref(),
                line_refs: request.line_refs.as_deref(),
                arrivals: request.direction.as_deref() == Some("arrivals"),
            };
            let mut state = source.state.lock().unwrap();
            crate::departures::compute_stop_departures(source, &mut state, &area_id, now_ms(), &query)
        };
        let passed_call_detection = source.options.passed_call_detection;
        for request_id in &entry.request_ids {
            let reply = StopDeparturesReply {
                request_id,
                stop_area_ref: &request.stop_area_ref,
                departures: &departures,
                excluded_journeys: if excluded.is_empty() { None } else { Some(&excluded) },
                passed_call_detection,
            };
            let result: redis::RedisResult<()> =
                redis::cmd("PUBLISH").arg("stop-departures:reply").arg(to_json(&reply)).query_async(&mut redis).await;
            if let Err(error) = result {
                log::provider()
                    .error(&format!("Failed to answer stop departures for {}", request.stop_area_ref), Some(&error));
            }
        }
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct JourneyCallsRequestJourney {
    journey_ref: String,
    service_date: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct JourneyCallsRequest {
    request_id: String,
    journeys: Vec<JourneyCallsRequestJourney>,
    #[serde(default)]
    fares: bool,
    expires_at: Option<f64>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct JourneyCallsReplyJourney {
    journey_ref: String,
    service_date: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    calls: Option<Vec<JourneyCallsReplyCall>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    fares: Option<JourneyFares>,
}

pub async fn serve_journey_calls(
    client: redis::Client,
    mut redis: ConnectionManager,
    provider_id: String,
    sources: Vec<Arc<Source>>,
) {
    let (sender, mut receiver) = mpsc::unbounded_channel::<String>();
    tokio::spawn(subscribe(client, format!("journey-calls:request:{provider_id}"), sender));
    log::provider().info("Serving journey calls requests");

    let mut pending: std::collections::VecDeque<(JourneyCallsRequest, f64)> = std::collections::VecDeque::new();
    let mut dropped = 0usize;
    let accept =
        |message: String, pending: &mut std::collections::VecDeque<(JourneyCallsRequest, f64)>, dropped: &mut usize| {
            let request: JourneyCallsRequest = match serde_json::from_str(&message) {
                Ok(request) => request,
                Err(_) => {
                    let preview: String = message.chars().take(200).collect();
                    log::provider().warn(&format!("Rejected a malformed journey calls request: {preview}"), None);
                    return;
                }
            };
            if request.journeys.iter().any(|journey| crate::util::date::Day::parse(&journey.service_date).is_none()) {
                let preview: String = message.chars().take(200).collect();
                log::provider().warn(&format!("Rejected a malformed journey calls request: {preview}"), None);
                return;
            }
            if pending.len() >= MAX_PENDING_CALLS_REQUESTS {
                *dropped += 1;
                return;
            }
            let expires_at = request.expires_at.unwrap_or(now_ms() as f64 + DEFAULT_CALLS_REQUEST_TTL_MS);
            pending.push_back((request, expires_at));
        };

    loop {
        if pending.is_empty() {
            if dropped > 0 {
                log::provider().warn(&format!("Dropped {dropped} journey calls requests: too many pending"), None);
                dropped = 0;
            }
            match receiver.recv().await {
                Some(message) => accept(message, &mut pending, &mut dropped),
                None => return,
            }
        }
        while let Ok(message) = receiver.try_recv() {
            accept(message, &mut pending, &mut dropped);
        }
        let Some((request, expires_at)) = pending.pop_front() else {
            continue;
        };
        let mut journeys = Vec::with_capacity(request.journeys.len());
        let mut expired = false;
        for (index, journey) in request.journeys.into_iter().enumerate() {
            if expires_at <= now_ms() as f64 {
                expired = true;
                break;
            }
            let computed = match crate::departures::compute_journey_calls(
                &sources,
                &journey.journey_ref,
                &journey.service_date,
                request.fares,
            ) {
                Ok(computed) => computed,
                Err(error) => {
                    log::provider()
                        .error(&format!("Failed to answer journey calls request {}", request.request_id), Some(&error));
                    expired = true;
                    break;
                }
            };
            let (calls, fares) = computed.map(|journey| (journey.calls, journey.fares)).unzip();
            journeys.push(JourneyCallsReplyJourney {
                journey_ref: journey.journey_ref,
                service_date: journey.service_date,
                calls,
                fares: fares.flatten(),
            });
            if index % 50 == 49 {
                tokio::task::yield_now().await;
            }
        }
        if expired {
            continue;
        }
        let reply = serde_json::json!({ "requestId": request.request_id, "journeys": journeys });
        let result: redis::RedisResult<()> =
            redis::cmd("PUBLISH").arg("journey-calls:reply").arg(to_json(&reply)).query_async(&mut redis).await;
        if let Err(error) = result {
            log::provider()
                .error(&format!("Failed to answer journey calls request {}", request.request_id), Some(&error));
        }
    }
}
