use std::collections::HashMap;

use indexmap::IndexMap;
use redis::aio::ConnectionManager;
use serde::Serialize;

use crate::journeys::published::direction_of;
use crate::realtime::rt::{Alert, EntitySelector, TimeRange, TranslatedImage, TranslatedString};
use crate::source::{Source, network_resolver};
use crate::static_gtfs::StaticGtfs;
use crate::util::json::to_json;
use crate::util::refs::stop_area_ref;
use crate::util::time::{instant_string, now_ms};

const HEARTBEAT_MS: i64 = 60_000;

const CAUSES: [&str; 13] = [
    "UNKNOWN_CAUSE",
    "OTHER_CAUSE",
    "TECHNICAL_PROBLEM",
    "STRIKE",
    "DEMONSTRATION",
    "ACCIDENT",
    "HOLIDAY",
    "WEATHER",
    "MAINTENANCE",
    "CONSTRUCTION",
    "POLICE_ACTIVITY",
    "MEDICAL_EMERGENCY",
    "SPECIAL_EVENT",
];
const EFFECTS: [&str; 11] = [
    "NO_SERVICE",
    "REDUCED_SERVICE",
    "SIGNIFICANT_DELAYS",
    "DETOUR",
    "ADDITIONAL_SERVICE",
    "MODIFIED_SERVICE",
    "OTHER_EFFECT",
    "UNKNOWN_EFFECT",
    "STOP_MOVED",
    "NO_EFFECT",
    "ACCESSIBILITY_ISSUE",
];
const SEVERITIES: [&str; 4] = ["UNKNOWN_SEVERITY", "INFO", "WARNING", "SEVERE"];

#[derive(Serialize, Clone)]
pub struct Text {
    text: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    language: Option<String>,
}

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct Image {
    url: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    media_type: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    language: Option<String>,
}

#[derive(Serialize, Clone)]
pub struct Period {
    #[serde(skip_serializing_if = "Option::is_none")]
    start: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    end: Option<String>,
}

#[derive(Serialize, Clone, Default)]
#[serde(rename_all = "camelCase")]
pub struct InformedEntity {
    network_ref: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    journey_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    service_date: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    line_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    direction: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    stop_area_ref: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    stop_ref: Option<String>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct ServiceAlert {
    id: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    cause: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    effect: Option<&'static str>,
    #[serde(skip_serializing_if = "Option::is_none")]
    severity: Option<&'static str>,
    active_periods: Vec<Period>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    communication_periods: Vec<Period>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    impact_periods: Vec<Period>,
    header: Vec<Text>,
    #[serde(skip_serializing_if = "Option::is_none")]
    description: Option<Vec<Text>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    url: Option<Vec<Text>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    image: Option<Vec<Image>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    image_alternative_text: Option<Vec<Text>>,
    informed_entities: Vec<InformedEntity>,
}

fn translated_text(value: Option<&TranslatedString>) -> Option<Vec<Text>> {
    let texts: Vec<Text> = value?
        .translation
        .iter()
        .filter(|translation| !translation.text.trim().is_empty())
        .map(|translation| Text {
            text: translation.text.clone(),
            language: translation.language.clone().filter(|language| !language.is_empty()),
        })
        .collect();
    if texts.is_empty() { None } else { Some(texts) }
}

fn translated_image(value: Option<&TranslatedImage>) -> Option<Vec<Image>> {
    let images: Vec<Image> = value?
        .localized_image
        .iter()
        .filter(|image| !image.url.trim().is_empty())
        .filter(|image| image.media_type.is_empty() || image.media_type.starts_with("image/"))
        .map(|image| Image {
            url: image.url.clone(),
            media_type: Some(image.media_type.clone()).filter(|media_type| !media_type.is_empty()),
            language: image.language.clone().filter(|language| !language.is_empty()),
        })
        .collect();
    if images.is_empty() { None } else { Some(images) }
}

fn iso(seconds: Option<u64>) -> Option<String> {
    seconds.filter(|seconds| *seconds > 0).map(|seconds| instant_string(seconds as i64 * 1000))
}

fn periods(ranges: &[TimeRange]) -> Vec<Period> {
    ranges
        .iter()
        .filter_map(|range| {
            let period = Period { start: iso(range.start), end: iso(range.end) };
            if period.start.is_none() && period.end.is_none() { None } else { Some(period) }
        })
        .collect()
}

fn service_date(start_date: Option<&str>) -> Option<String> {
    let value = start_date?;
    if value.len() == 8 && value.bytes().all(|b| b.is_ascii_digit()) {
        Some(format!("{}-{}-{}", &value[0..4], &value[4..6], &value[6..8]))
    } else {
        None
    }
}

fn known(values: &[&'static str], value: Option<i32>) -> Option<&'static str> {
    let index = value? as usize;
    values.get(index.checked_sub(1)?).copied()
}

fn build_service_alerts(
    source: &Source,
    st: &StaticGtfs,
    alerts: &[(String, Alert)],
    now: i64,
    source_network_refs: &[String],
) -> Vec<ServiceAlert> {
    if alerts.is_empty() {
        return Vec::new();
    }
    let mut network_of = network_resolver(source, st);
    let mut trip_of_route: Option<HashMap<u32, u32>> = None;
    let mut trip_for_route = |route: u32| -> Option<u32> {
        trip_of_route
            .get_or_insert_with(|| {
                let mut index = HashMap::new();
                for trip in st.valid_trips() {
                    index.entry(st.trip(trip).route).or_insert(trip);
                }
                index
            })
            .get(&route)
            .copied()
    };

    let mut resolve_selector = |selector: &EntitySelector| -> Vec<InformedEntity> {
        let descriptor = selector.trip.as_ref();
        let trip_id = descriptor.and_then(|trip| trip.trip_id.as_deref());
        let trip = trip_id.and_then(|trip_id| st.trip_by_id.get(trip_id).copied());
        if trip_id.is_some() && trip.is_none() {
            return Vec::new();
        }
        let route_id: Option<String> = selector
            .route_id
            .clone()
            .or_else(|| if trip.is_none() { descriptor.and_then(|trip| trip.route_id.clone()) } else { None });
        let direction_id = selector
            .direction_id
            .or_else(|| if trip.is_none() { descriptor.and_then(|trip| trip.direction_id) } else { None });

        if trip.is_none() && route_id.is_none() && selector.stop_id.is_none() {
            let Some(agency_id) = selector.agency_id.as_deref() else {
                return Vec::new();
            };
            if selector.route_type.is_some() {
                return Vec::new();
            }
            let mut by_network: IndexMap<String, Vec<u32>> = IndexMap::new();
            for (route_index, _) in st.routes.iter().enumerate() {
                let Some(trip) = trip_for_route(route_index as u32) else {
                    continue;
                };
                if let Some(network_ref) = network_of(trip) {
                    by_network.entry(network_ref).or_default().push(route_index as u32);
                }
            }
            let mut targets = Vec::new();
            for (network_ref, routes) in by_network {
                let agency_routes: Vec<u32> = routes
                    .iter()
                    .copied()
                    .filter(|&route| &*st.agencies[st.routes[route as usize].agency as usize].id == agency_id)
                    .collect();
                if agency_routes.is_empty() {
                    continue;
                }
                if agency_routes.len() == routes.len() {
                    targets.push(InformedEntity { network_ref, ..Default::default() });
                    continue;
                }
                for route in agency_routes {
                    targets.push(InformedEntity {
                        line_ref: Some(source.line_ref_of(&network_ref, &st.routes[route as usize].id)),
                        network_ref: network_ref.clone(),
                        ..Default::default()
                    });
                }
            }
            return targets;
        }

        let network_refs: Vec<String> = match (trip, &route_id) {
            (Some(trip), _) => network_of(trip).into_iter().collect(),
            (None, Some(route_id)) => {
                match st.route_by_id.get(route_id.as_str()).and_then(|&route| trip_for_route(route)) {
                    Some(trip) => network_of(trip).into_iter().collect(),
                    None => source_network_refs.to_vec(),
                }
            }
            (None, None) => source_network_refs.to_vec(),
        };

        network_refs
            .into_iter()
            .flat_map(|network_ref| {
                let mut base = InformedEntity { network_ref: network_ref.clone(), ..Default::default() };
                if let Some(trip) = trip {
                    base.journey_ref = Some(source.journey_ref_of(&network_ref, &st.trip(trip).id));
                    base.service_date = service_date(descriptor.and_then(|trip| trip.start_date.as_deref()));
                }
                if let Some(route_id) = &route_id {
                    base.line_ref = Some(source.line_ref_of(&network_ref, route_id));
                    base.direction = direction_of(direction_id);
                }
                let Some(stop_id) = selector.stop_id.as_deref() else {
                    return vec![base];
                };
                if !st.stop_by_id.contains_key(stop_id)
                    && let Some(area) = st.stop_areas.get(stop_id)
                {
                    let mut targets = vec![InformedEntity {
                        stop_area_ref: Some(stop_area_ref(&network_ref, &area.id)),
                        ..base.clone()
                    }];
                    for &stop in &area.stops {
                        targets.push(InformedEntity {
                            stop_ref: Some(source.stop_ref_of(&network_ref, &st.stop(stop).id)),
                            ..base.clone()
                        });
                    }
                    return targets;
                }
                vec![InformedEntity { stop_ref: Some(source.stop_ref_of(&network_ref, stop_id)), ..base }]
            })
            .collect()
    };

    let mut result = Vec::new();
    for (id, alert) in alerts {
        let active_periods = periods(&alert.active_period);
        let communication_periods = periods(&alert.communication_period);
        let impact_periods = periods(&alert.impact_period);
        if !active_periods.is_empty()
            && active_periods.iter().all(|period| {
                period
                    .end
                    .as_deref()
                    .and_then(|end| end.parse::<jiff::Timestamp>().ok())
                    .is_some_and(|end| end.as_millisecond() <= now)
            })
        {
            continue;
        }
        let informed_entities: Vec<InformedEntity> =
            alert.informed_entity.iter().flat_map(&mut resolve_selector).collect();
        if informed_entities.is_empty() {
            continue;
        }
        let header = translated_text(alert.header_text.as_ref());
        let description = translated_text(alert.description_text.as_ref());
        if header.is_none() && description.is_none() {
            continue;
        }
        let image = translated_image(alert.image.as_ref());
        let image_alternative_text =
            if image.is_some() { translated_text(alert.image_alternative_text.as_ref()) } else { None };
        result.push(ServiceAlert {
            id: format!("{}:{id}", source.id),
            cause: known(&CAUSES, alert.cause),
            effect: alert.effect.map(|_| known(&EFFECTS, alert.effect).unwrap_or("UNKNOWN_EFFECT")),
            severity: known(&SEVERITIES, alert.severity_level),
            active_periods,
            communication_periods,
            impact_periods,
            header: header.unwrap_or_default(),
            description,
            url: translated_text(alert.url.as_ref()),
            image,
            image_alternative_text,
            informed_entities,
        });
    }
    result
}

#[derive(Default)]
pub struct AlertPublisher {
    published: Option<(String, i64)>,
}

impl AlertPublisher {
    pub fn reset(&mut self) {
        self.published = None;
    }

    pub async fn publish(&mut self, redis: &mut ConnectionManager, provider_id: &str, source: &Source) {
        let now = now_ms();
        let alerts = {
            let state = source.state.lock().unwrap();
            if state.service_alerts.is_empty() && self.published.is_none() {
                return;
            }
            let Some(gtfs) = state.gtfs.as_ref() else {
                return;
            };
            let network_refs = source.network_refs(&state);
            build_service_alerts(source, &gtfs.st, &state.service_alerts, now, &network_refs)
        };
        let fingerprint = to_json(&alerts);
        if let Some((previous, at)) = &self.published
            && *previous == fingerprint
            && now - at < HEARTBEAT_MS
        {
            return;
        }
        let snapshot = serde_json::json!({
            "providerId": provider_id,
            "sourceId": source.id,
            "alerts": alerts,
            "updatedAt": instant_string(now),
        });
        let field = format!("{provider_id}:{}", source.id);
        let result: redis::RedisResult<()> =
            redis::cmd("HSET").arg("service-alerts").arg(&field).arg(to_json(&snapshot)).query_async(redis).await;
        if let Err(error) = result {
            source.log.error("Failed to publish service alerts", Some(&error));
            return;
        }
        let changed = self.published.as_ref().is_none_or(|(previous, _)| *previous != fingerprint);
        self.published = Some((fingerprint, now));
        if changed {
            source.log.info(&format!("Published {} service alerts", alerts.len()));
        }
    }
}
