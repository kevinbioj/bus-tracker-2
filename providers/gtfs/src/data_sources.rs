use std::sync::{Arc, Mutex};

use redis::aio::ConnectionManager;
use serde_json::{Map, Value, json};

use crate::config::License;
use crate::health::static_health;
use crate::source::Source;
use crate::util::json::to_json;
use crate::util::redact::redact_href;
use crate::util::time::{instant_string, now_ms};

/// Au-delà d'un certain silence, le serveur considère le provider comme arrêté.
const HEARTBEAT_MS: i64 = 300_000;

fn license_value(license: &License) -> Value {
    let mut value = Map::new();
    value.insert("name".into(), json!(license.name));
    if let Some(url) = &license.url {
        value.insert("url".into(), json!(url));
    }
    Value::Object(value)
}

pub fn build_manifest(provider_id: &str, source: &Source, now: i64) -> Map<String, Value> {
    let state = source.state.lock().unwrap();
    let static_feed = redact_href(&source.options.static_href);
    let realtime: Vec<(Value, bool)> = source
        .options
        .realtime_resources
        .iter()
        .map(|resource| &resource.href)
        .map(|href| {
            let redacted = redact_href(href);
            let mut feed = Map::new();
            feed.insert("href".into(), Value::String(redacted.href));
            if let Some(types) = state.observed_entity_types.get(href).filter(|types| !types.is_empty()) {
                feed.insert("entityTypes".into(), json!(types.iter().collect::<Vec<_>>()));
            }
            if let Some(health) = state.feed_healths.of(href, now) {
                feed.insert("health".into(), health.to_json());
            }
            (Value::Object(feed), redacted.redacted)
        })
        .collect();
    let carries_credential = source.options.static_auth.is_some()
        || static_feed.redacted
        || realtime.iter().any(|(_, redacted)| *redacted)
        || source.options.equipments.is_some_and(|feed| feed.is_authenticated());

    let mut static_value = Map::new();
    static_value.insert("href".into(), Value::String(static_feed.href));
    static_value.insert(
        "lastModified".into(),
        state
            .resource
            .as_ref()
            .and_then(|resource| resource.freshness.last_modified.clone())
            .map_or(Value::Null, Value::String),
    );
    if let Some(imported_at) = state.gtfs.as_ref().map(|gtfs| instant_string(gtfs.imported_at_ms)) {
        static_value.insert("importedAt".into(), Value::String(imported_at));
    }
    if let Some(health) = static_health(&state, now) {
        static_value.insert("health".into(), health.to_json());
    }

    let mut manifest = Map::new();
    manifest.insert("kind".into(), json!("GTFS"));
    manifest.insert("providerId".into(), json!(provider_id));
    manifest.insert("sourceId".into(), json!(source.id));
    manifest.insert("networkRefs".into(), json!(source.network_refs(&state)));
    manifest.insert("staticFeed".into(), Value::Object(static_value));
    manifest.insert("realtimeFeeds".into(), Value::Array(realtime.into_iter().map(|(feed, _)| feed).collect()));
    if let Some(feed) = source.options.equipments {
        let license = feed.license().as_ref().map(license_value);
        let feeds: Vec<Value> = feed
            .datasets()
            .iter()
            .map(|href| {
                let mut value = Map::new();
                value.insert("href".into(), json!(href));
                if let Some(license) = &license {
                    value.insert("license".into(), license.clone());
                }
                Value::Object(value)
            })
            .collect();
        manifest.insert("equipmentFeeds".into(), Value::Array(feeds));
    }
    if let Some(license) = &source.options.license {
        manifest.insert("license".into(), license_value(license));
    }
    manifest.insert("authenticated".into(), json!(carries_credential));
    manifest
}

pub struct DataSourcesPublisher {
    provider_id: String,
    sources: Vec<Arc<Source>>,
    published: Mutex<Option<(String, i64)>>,
}

impl DataSourcesPublisher {
    pub fn new(provider_id: &str, sources: Vec<Arc<Source>>) -> DataSourcesPublisher {
        DataSourcesPublisher { provider_id: provider_id.to_owned(), sources, published: Mutex::new(None) }
    }

    pub async fn publish(&self, redis: &mut ConnectionManager, force: bool) {
        // Une source dont l'import a échoué ignore parfois encore ses réseaux : elle est annoncée malgré
        // tout, le serveur conservant ceux qu'il lui connaît.
        let now = now_ms();
        let manifests: Vec<Map<String, Value>> =
            self.sources.iter().map(|source| build_manifest(&self.provider_id, source, now)).collect();
        let fingerprint = to_json(&manifests);
        if !force
            && let Some((published, at)) = self.published.lock().unwrap().as_ref()
            && *published == fingerprint
            && now - at < HEARTBEAT_MS
        {
            return;
        }
        let updated_at = instant_string(now);
        let payload: Vec<Value> = manifests
            .into_iter()
            .map(|mut manifest| {
                manifest.insert("updatedAt".into(), json!(updated_at));
                Value::Object(manifest)
            })
            .collect();
        let result: redis::RedisResult<()> =
            redis::cmd("PUBLISH").arg("data-sources").arg(to_json(&payload)).query_async(redis).await;
        match result {
            Ok(()) => *self.published.lock().unwrap() = Some((fingerprint, now)),
            Err(error) => crate::util::log::provider().error("Failed to publish data source manifests", Some(&error)),
        }
    }
}
