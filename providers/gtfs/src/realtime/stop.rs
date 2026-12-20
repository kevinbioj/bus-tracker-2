use std::sync::Arc;

use crate::realtime::rt::{RtStop, TranslatedString};
use crate::static_gtfs::Stop;

#[derive(Clone, PartialEq)]
pub struct RealtimeStop {
    pub id: String,
    pub name: String,
    pub latitude: f64,
    pub longitude: f64,
    pub platform_code: Option<String>,
    pub time_zone: Option<String>,
    pub parent_station_id: Option<String>,
}

impl RealtimeStop {
    pub fn to_stop(&self) -> Stop {
        Stop {
            id: Arc::from(self.id.as_str()),
            name: Arc::from(self.name.as_str()),
            latitude: self.latitude,
            longitude: self.longitude,
            platform_code: self.platform_code.as_deref().map(Arc::from),
            time_zone: self.time_zone.as_deref().map(Arc::from),
            parent_station_id: self.parent_station_id.as_deref().map(Arc::from),
            wheelchair_boarding: None,
            code: None,
        }
    }
}

fn translation(value: Option<&TranslatedString>) -> Option<String> {
    let text = &value?.translation.first()?.text;
    if text.is_empty() { None } else { Some(text.clone()) }
}

pub fn stop_from_rt(stop: &RtStop) -> Option<RealtimeStop> {
    let name = translation(stop.stop_name.as_ref());
    let (Some(id), Some(name)) = (stop.stop_id.clone(), name) else {
        return None;
    };
    Some(RealtimeStop {
        id,
        name,
        latitude: stop.stop_lat? as f64,
        longitude: stop.stop_lon? as f64,
        platform_code: translation(stop.platform_code.as_ref()),
        time_zone: stop.stop_timezone.clone(),
        parent_station_id: stop.parent_station.clone().filter(|parent| !parent.is_empty()),
    })
}
