use std::sync::{Arc, Mutex};

use redis::aio::ConnectionManager;
use serde_json::{Map, Value, json};

use crate::source::Source;
use crate::util::json::to_json;
use crate::util::redact::redact_href;
use crate::util::time::{instant_string, now_ms};

fn build_manifest(provider_id: &str, source: &Source) -> Map<String, Value> {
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
            (Value::Object(feed), redacted.redacted)
        })
        .collect();
    let carries_credential =
        source.options.static_auth.is_some() || static_feed.redacted || realtime.iter().any(|(_, redacted)| *redacted);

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

    let mut manifest = Map::new();
    manifest.insert("kind".into(), json!("GTFS"));
    manifest.insert("providerId".into(), json!(provider_id));
    manifest.insert("sourceId".into(), json!(source.id));
    manifest.insert("networkRefs".into(), json!(source.network_refs(&state)));
    manifest.insert("staticFeed".into(), Value::Object(static_value));
    manifest.insert("realtimeFeeds".into(), Value::Array(realtime.into_iter().map(|(feed, _)| feed).collect()));
    if let Some(license) = &source.options.license {
        let mut value = Map::new();
        value.insert("name".into(), json!(license.name));
        if let Some(url) = &license.url {
            value.insert("url".into(), json!(url));
        }
        manifest.insert("license".into(), Value::Object(value));
    }
    manifest.insert("authenticated".into(), json!(carries_credential));
    manifest
}

pub struct DataSourcesPublisher {
    provider_id: String,
    sources: Vec<Arc<Source>>,
    published: Mutex<Option<String>>,
}

impl DataSourcesPublisher {
    pub fn new(provider_id: &str, sources: Vec<Arc<Source>>) -> DataSourcesPublisher {
        DataSourcesPublisher { provider_id: provider_id.to_owned(), sources, published: Mutex::new(None) }
    }

    pub async fn publish(&self, redis: &mut ConnectionManager, force: bool) {
        let manifests: Vec<Map<String, Value>> = self
            .sources
            .iter()
            .map(|source| build_manifest(&self.provider_id, source))
            .filter(|manifest| manifest["networkRefs"].as_array().is_some_and(|refs| !refs.is_empty()))
            .collect();
        if manifests.is_empty() {
            return;
        }
        let fingerprint = to_json(&manifests);
        if !force && self.published.lock().unwrap().as_deref() == Some(fingerprint.as_str()) {
            return;
        }
        let updated_at = instant_string(now_ms());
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
            Ok(()) => *self.published.lock().unwrap() = Some(fingerprint),
            Err(error) => crate::util::log::provider().error("Failed to publish data source manifests", Some(&error)),
        }
    }
}
