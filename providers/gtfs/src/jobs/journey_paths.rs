use std::collections::HashMap;
use std::sync::Arc;

use base64::Engine;
use redis::aio::ConnectionManager;
use sha1::Digest;

use super::compute_journeys::PathValue;

struct Published {
    source: usize,
    digest: String,
    at_ms: i64,
}

pub struct JourneyPathPublisher {
    ttl_seconds: u64,
    refresh_ms: i64,
    published: HashMap<String, Published>,
}

impl JourneyPathPublisher {
    pub fn new(ttl_seconds: u64, refresh_ms: i64) -> JourneyPathPublisher {
        JourneyPathPublisher { ttl_seconds, refresh_ms, published: HashMap::new() }
    }

    pub fn reset(&mut self) {
        self.published.clear();
    }

    pub async fn publish(
        &mut self,
        redis: &mut ConnectionManager,
        paths: &[(String, PathValue)],
        now: i64,
    ) -> redis::RedisResult<()> {
        let ttl_ms = self.ttl_seconds as i64 * 1000;
        self.published.retain(|_, published| now - published.at_ms < ttl_ms);

        let mut pipe = redis::pipe();
        let mut written: Vec<(String, usize, String)> = Vec::new();
        for (reference, path) in paths {
            let source = match path {
                PathValue::Shape(shape) => Arc::as_ptr(shape) as usize,
                PathValue::Cancelled(cancelled) => Arc::as_ptr(cancelled) as usize,
            };
            let previous = self.published.get(reference);
            let fresh = previous.is_some_and(|previous| now - previous.at_ms < self.refresh_ms);
            if fresh && previous.is_some_and(|previous| previous.source == source) {
                continue;
            }
            let payload = match path {
                PathValue::Shape(shape) => shape.to_path_json(),
                PathValue::Cancelled(cancelled) => cancelled.to_json(),
            };
            let digest = base64::engine::general_purpose::STANDARD.encode(sha1::Sha1::digest(payload.as_bytes()));
            if fresh && previous.is_some_and(|previous| previous.digest == digest) {
                let at_ms = previous.unwrap().at_ms;
                self.published.insert(reference.clone(), Published { source, digest, at_ms });
                continue;
            }
            pipe.cmd("SET").arg(reference).arg(payload).arg("EX").arg(self.ttl_seconds).ignore();
            written.push((reference.clone(), source, digest));
        }
        if written.is_empty() {
            return Ok(());
        }
        pipe.query_async::<()>(redis).await?;
        for (reference, source, digest) in written {
            self.published.insert(reference, Published { source, digest, at_ms: now });
        }
        Ok(())
    }
}
