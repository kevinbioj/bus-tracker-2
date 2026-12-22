use std::collections::HashMap;

use serde_json::{Map, Value, json};

use crate::source::SourceState;
use crate::util::time::{instant_string, local_to_epoch_ms, system_today};

/// Bien des erreurs ne durent qu'un cycle : une panne n'est annoncée que si elle persiste.
const FAILURE_GRACE_MS: i64 = 300_000;
/// Les flux sains les plus lents renouvellent leur en-tête toutes les trois minutes environ.
const FROZEN_AFTER_MS: i64 = 600_000;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Health {
    pub status: &'static str,
    pub since_ms: Option<i64>,
}

impl Health {
    fn new(status: &'static str) -> Health {
        Health { status, since_ms: None }
    }

    fn since(status: &'static str, since_ms: i64) -> Health {
        Health { status, since_ms: Some(since_ms) }
    }

    pub fn to_json(self) -> Value {
        let mut value = Map::new();
        value.insert("status".into(), json!(self.status));
        if let Some(since_ms) = self.since_ms {
            value.insert("since".into(), json!(instant_string(since_ms)));
        }
        Value::Object(value)
    }
}

/// Issue d'une lecture de flux temps réel. Un flux servi depuis le cache n'en produit pas.
#[derive(Clone, Copy, Debug)]
pub enum FeedReading {
    Failed,
    Read {
        header_timestamp: u64,
        empty: bool,
        /// Horaires ou positions : seuls ces contenus vieillissent, un flux d'alertes peut rester
        /// légitimement inchangé.
        perishable: bool,
    },
}

#[derive(Default)]
struct FeedRecord {
    failing_since: Option<i64>,
    /// Dernier horodatage d'en-tête et instant auquel il a été vu pour la première fois. C'est son
    /// immobilité qui compte, et non son âge : certains producteurs ont une horloge décalée.
    header: Option<(u64, i64)>,
    last_read: Option<Health>,
}

#[derive(Default)]
pub struct FeedHealths {
    records: HashMap<String, FeedRecord>,
}

impl FeedHealths {
    pub fn record(&mut self, href: &str, reading: FeedReading, now: i64) {
        let record = self.records.entry(href.to_owned()).or_default();
        let FeedReading::Read { header_timestamp, empty, perishable } = reading else {
            record.failing_since.get_or_insert(now);
            return;
        };
        record.failing_since = None;
        let unchanged_since = match record.header {
            Some((known, seen_at)) if known == header_timestamp => seen_at,
            _ => {
                record.header = Some((header_timestamp, now));
                now
            }
        };
        record.last_read = Some(if empty {
            Health::new("EMPTY")
        } else if perishable && header_timestamp != 0 && now - unchanged_since >= FROZEN_AFTER_MS {
            let published_at = i64::try_from(header_timestamp).unwrap_or(i64::MAX).saturating_mul(1000);
            Health::since("FROZEN", published_at.min(unchanged_since))
        } else {
            Health::new("OK")
        });
    }

    /// `None` tant que rien ne permet de conclure, au démarrage notamment.
    pub fn of(&self, href: &str, now: i64) -> Option<Health> {
        let record = self.records.get(href)?;
        match record.failing_since {
            Some(since) if now - since >= FAILURE_GRACE_MS => Some(Health::since("UNAVAILABLE", since)),
            _ => record.last_read,
        }
    }
}

pub fn static_health(state: &SourceState, now: i64) -> Option<Health> {
    let failing_since = state.static_failing_since.filter(|since| now - since >= FAILURE_GRACE_MS);
    let Some(gtfs) = state.gtfs.as_ref() else {
        return failing_since.map(|since| Health::since("UNAVAILABLE", since));
    };
    if let Some(last_day) = gtfs.last_service_day
        && last_day < system_today()
    {
        let zone = gtfs.st.agencies.first().map_or("UTC", |agency| &*agency.time_zone);
        return Some(Health::since("EXPIRED", local_to_epoch_ms(zone, last_day.add(1), 0)));
    }
    Some(failing_since.map_or(Health::new("OK"), |since| Health::since("UPDATE_FAILED", since)))
}
