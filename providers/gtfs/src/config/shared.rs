use std::collections::HashMap;

use super::{
    ExcludeScheduled, JourneyVehicleHook, License, MapRealtime, Mode, NetworkRefHook, RealtimeResource, SourceOptions,
    StaleCheck,
};
use crate::realtime::rt::{Alert, VehiclePosition};
use crate::static_gtfs::StaticGtfs;
use crate::util::js::{js_slice, nth_index_of};

pub fn licence_ouverte_1() -> Option<License> {
    Some(License {
        name: "Licence Ouverte 1.0".to_owned(),
        url: Some("https://ia.numerique.gouv.fr/licence-ouverte-open-licence/".to_owned()),
    })
}

pub fn licence_ouverte_2() -> Option<License> {
    Some(License {
        name: "Licence Ouverte 2.0".to_owned(),
        url: Some("https://ia.numerique.gouv.fr/licence-ouverte-open-licence/".to_owned()),
    })
}

pub fn licence_mobilites() -> Option<License> {
    Some(License {
        name: "Licence Mobilités".to_owned(),
        url: Some("https://wiki.lafabriquedesmobilites.fr/wiki/Licence_Mobilités".to_owned()),
    })
}

pub fn odbl() -> Option<License> {
    Some(License { name: "ODbL".to_owned(), url: Some("https://opendatacommons.org/licenses/odbl/1-0/".to_owned()) })
}

pub fn env(name: &str) -> Option<String> {
    std::env::var(name).ok()
}

pub fn env_or_undefined(name: &str) -> String {
    env(name).unwrap_or_else(|| "undefined".to_owned())
}

pub fn env_key(name: &str) -> Option<String> {
    env(name).filter(|value| !value.is_empty())
}

pub fn constant(value: &'static str) -> NetworkRefHook {
    Box::new(move |_, _, _| Some(value.to_owned()))
}

pub fn constant_operator(value: &'static str) -> JourneyVehicleHook {
    Box::new(move |_, _| Some(value.to_owned()))
}

pub fn last_served_stop_name() -> JourneyVehicleHook {
    Box::new(|journey, _| journey?.last_served_stop_name())
}

pub fn last_stop_name() -> JourneyVehicleHook {
    Box::new(|journey, _| journey?.last_stop_name())
}

pub fn last_served_stop_name_or_headsign() -> JourneyVehicleHook {
    Box::new(|journey, _| {
        let journey = journey?;
        journey.last_served_stop_name().or_else(|| journey.headsign().map(str::to_owned))
    })
}

pub fn label_or_last_served_stop_name() -> JourneyVehicleHook {
    Box::new(|journey, vehicle| {
        vehicle.and_then(|vehicle| vehicle.label.clone()).or_else(|| journey?.last_served_stop_name())
    })
}

pub fn label_or_headsign() -> JourneyVehicleHook {
    Box::new(|journey, vehicle| {
        vehicle
            .and_then(|vehicle| vehicle.label.clone())
            .or_else(|| journey.and_then(|journey| journey.headsign().map(str::to_owned)))
    })
}

pub fn headsign() -> JourneyVehicleHook {
    Box::new(|journey, _| journey?.headsign().map(str::to_owned))
}

pub fn netex_line_ref(line_ref: &str) -> String {
    js_slice(line_ref, nth_index_of(line_ref, ":", 2) + 1, Some(nth_index_of(line_ref, ":", 3))).to_owned()
}

pub fn netex_stop_ref(stop_ref: &str) -> String {
    js_slice(stop_ref, nth_index_of(stop_ref, ":", 3) + 1, Some(nth_index_of(stop_ref, ":", 4))).to_owned()
}

pub fn netex_trip_ref(trip_ref: &str) -> String {
    js_slice(trip_ref, nth_index_of(trip_ref, ":", 2) + 1, Some(nth_index_of(trip_ref, ":", 3))).to_owned()
}

pub fn split_nth(value: &str, separator: &str, index: usize) -> Option<String> {
    value.split(separator).nth(index).map(str::to_owned)
}

pub fn split_nth_or_undefined(value: &str, separator: &str, index: usize) -> String {
    split_nth(value, separator, index).unwrap_or_else(|| "undefined".to_owned())
}

pub fn after_last(value: &str, pattern: &str) -> String {
    match value.rfind(pattern) {
        Some(index) => value[index + pattern.len()..].to_owned(),
        None => value.to_owned(),
    }
}

pub fn after_first(value: &str, pattern: &str) -> String {
    match value.find(pattern) {
        Some(index) => value[index + pattern.len()..].to_owned(),
        None => value.to_owned(),
    }
}

pub fn pad_start(value: &str, length: usize, fill: char) -> String {
    let count = value.encode_utf16().count();
    if count >= length {
        return value.to_owned();
    }
    let mut padded: String = std::iter::repeat_n(fill, length - count).collect();
    padded.push_str(value);
    padded
}

pub fn label_vehicle_ref(source: &mut SourceOptions) {
    source.get_vehicle_ref = Some(Box::new(|vehicle, _| vehicle?.label.clone()));
}

pub fn id_vehicle_ref(source: &mut SourceOptions) {
    source.get_vehicle_ref = Some(Box::new(|vehicle, _| vehicle?.id.clone()));
}

pub fn no_vehicle_ref(source: &mut SourceOptions) {
    source.get_vehicle_ref = Some(Box::new(|_, _| None));
}

pub fn vehicle_id_from_label(mut vehicle: VehiclePosition, _: &StaticGtfs) -> Option<VehiclePosition> {
    if let Some(descriptor) = vehicle.vehicle.as_mut() {
        descriptor.id = descriptor.label.clone();
    }
    Some(vehicle)
}

pub fn detach_hubup_service_trips(mut vehicle: VehiclePosition, _: &StaticGtfs) -> Option<VehiclePosition> {
    static PATTERN: std::sync::OnceLock<regex::Regex> = std::sync::OnceLock::new();
    let pattern = PATTERN.get_or_init(|| regex::Regex::new(r"(?:DM|MISC|[0-9]{6})-.+").unwrap());
    let route_id = vehicle.trip.as_ref().map(|trip| trip.route_id.as_deref().unwrap_or("undefined"));
    if pattern.is_match(route_id.unwrap_or("undefined")) {
        vehicle.trip = None;
    }
    Some(vehicle)
}

pub fn zenbus(
    id: &'static str,
    dataset: &str,
    vehicles: Option<HashMap<&'static str, &'static str>>,
    license: Option<License>,
) -> SourceOptions {
    let mut source = SourceOptions::new(id, &format!("https://zenbus.net/gtfs/static/download.zip?dataset={dataset}"));
    source.license = license;
    source.stale_check = StaleCheck::Zenbus;
    source.realtime_resources = vec![rt(&format!("https://zenbus.net/gtfs/rt/poll.proto?dataset={dataset}"))];
    source.max_vehicle_position_age_ms = Some(10 * 60_000);
    source.mode = Mode::NoTu;
    source.exclude_scheduled = ExcludeScheduled::Always;
    source.get_vehicle_ref = Some(Box::new(move |vehicle, _| {
        let vehicles = vehicles.as_ref()?;
        let id = vehicle?.id.as_deref()?;
        let tablet = js_slice(id, nth_index_of(id, ":", 2) + 1, Some(nth_index_of(id, ":", 3)));
        vehicles.get(tablet).map(|number| (*number).to_owned())
    }));
    source.map_line_ref = Some(Box::new(netex_line_ref));
    source.map_stop_ref = Some(Box::new(netex_stop_ref));
    source
}

pub fn pysae(id: &'static str, group: &str, license: Option<License>) -> SourceOptions {
    const API: &str = "https://api.pysae.com/api/v4";
    let mut source = SourceOptions::new(id, &format!("{API}/groups/{group}/gtfs/pub"));
    source.stale_check = StaleCheck::Pysae;
    source.license = license;
    source.realtime_resources = vec![rt(&format!("{API}/groups/{group}/gtfs-rt"))];
    source.mode = Mode::NoTu;
    source.exclude_scheduled = ExcludeScheduled::Always;
    label_vehicle_ref(&mut source);
    source
}

pub fn rt(href: &str) -> RealtimeResource {
    RealtimeResource { href: href.to_owned(), poll_ms: None }
}

pub fn rt_polled(href: &str, poll_ms: i64) -> RealtimeResource {
    RealtimeResource { href: href.to_owned(), poll_ms: Some(poll_ms) }
}

pub fn source(
    id: &'static str,
    license: Option<License>,
    static_href: &str,
    realtime: Vec<RealtimeResource>,
) -> SourceOptions {
    let mut source = SourceOptions::new(id, static_href);
    source.license = license;
    source.realtime_resources = realtime;
    source
}

pub fn cityway(
    id: &'static str,
    license: Option<License>,
    static_href: &str,
    realtime: Vec<RealtimeResource>,
) -> SourceOptions {
    let mut source = source(id, license, static_href, realtime);
    source.stale_check = StaleCheck::Cityway;
    source
}

pub fn opendatasoft(
    id: &'static str,
    license: Option<License>,
    static_href: &str,
    realtime: Vec<RealtimeResource>,
) -> SourceOptions {
    let mut source = source(id, license, static_href, realtime);
    source.stale_check = StaleCheck::Opendatasoft;
    source
}

pub fn strip_bearing_and_use_label(mut vehicle: VehiclePosition, gtfs: &StaticGtfs) -> Option<VehiclePosition> {
    if let Some(position) = vehicle.position.as_mut() {
        position.bearing = None;
    }
    vehicle_id_from_label(vehicle, gtfs)
}

pub fn strip_alert_prefixes(line_prefix: &'static str, stop_prefix: &'static str) -> MapRealtime<Alert> {
    Box::new(move |mut alert, _| {
        for entity in &mut alert.informed_entity {
            if let Some(route_id) = &entity.route_id {
                entity.route_id = Some(route_id.strip_prefix(line_prefix).unwrap_or(route_id).to_owned());
            }
            if let Some(stop_id) = &entity.stop_id {
                entity.stop_id = Some(stop_id.strip_prefix(stop_prefix).unwrap_or(stop_id).to_owned());
            }
        }
        Some(alert)
    })
}
