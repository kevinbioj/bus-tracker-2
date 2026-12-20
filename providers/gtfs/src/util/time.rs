use std::collections::HashMap;
use std::sync::{Mutex, OnceLock, RwLock};

use jiff::Timestamp;
use jiff::tz::TimeZone;

use crate::util::date::Day;

#[cfg(test)]
thread_local! {
    pub static TEST_NOW_MS: std::cell::Cell<Option<i64>> = const { std::cell::Cell::new(None) };
}

pub fn now_ms() -> i64 {
    #[cfg(test)]
    if let Some(now) = TEST_NOW_MS.with(|now| now.get()) {
        return now;
    }
    static FAKE_NOW: OnceLock<Option<i64>> = OnceLock::new();
    if let Some(fake) =
        *FAKE_NOW.get_or_init(|| std::env::var("BT_FAKE_NOW_MS").ok().and_then(|value| value.parse().ok()))
    {
        return fake;
    }
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|duration| duration.as_millis() as i64)
        .unwrap_or_default()
}

fn time_zones() -> &'static RwLock<HashMap<String, TimeZone>> {
    static ZONES: OnceLock<RwLock<HashMap<String, TimeZone>>> = OnceLock::new();
    ZONES.get_or_init(Default::default)
}

pub fn time_zone(name: &str) -> TimeZone {
    if let Some(zone) = time_zones().read().unwrap().get(name) {
        return zone.clone();
    }
    let zone = TimeZone::get(name).unwrap_or(TimeZone::UTC);
    time_zones().write().unwrap().insert(name.to_owned(), zone.clone());
    zone
}

pub fn offset_ms(zone: &str, epoch_ms: i64) -> i64 {
    let timestamp = Timestamp::from_millisecond(epoch_ms).unwrap_or(Timestamp::UNIX_EPOCH);
    time_zone(zone).to_offset(timestamp).seconds() as i64 * 1000
}

pub fn local_to_epoch_ms(zone: &str, day: Day, secs_in_day: u32) -> i64 {
    let (year, month, date) = day.ymd();
    let datetime = jiff::civil::date(year as i16, month as i8, date as i8).at(
        (secs_in_day / 3600) as i8,
        ((secs_in_day % 3600) / 60) as i8,
        (secs_in_day % 60) as i8,
        0,
    );
    time_zone(zone)
        .to_ambiguous_timestamp(datetime)
        .compatible()
        .map(|timestamp| timestamp.as_millisecond())
        .unwrap_or_default()
}

pub fn system_today() -> Day {
    let datetime = TimeZone::system().to_datetime(Timestamp::from_millisecond(now_ms()).unwrap());
    Day::from_ymd(datetime.year() as i32, datetime.month() as u32, datetime.day() as u32)
}

pub fn system_hour() -> i32 {
    TimeZone::system().to_datetime(Timestamp::from_millisecond(now_ms()).unwrap()).hour() as i32
}

pub fn millis_until_next_system_midnight() -> u64 {
    let zone = TimeZone::system();
    let now = now_ms();
    let tomorrow = zone.to_datetime(Timestamp::from_millisecond(now).unwrap()).date().tomorrow().unwrap();
    let midnight = zone
        .to_ambiguous_timestamp(tomorrow.at(0, 0, 0, 0))
        .compatible()
        .map(|timestamp| timestamp.as_millisecond())
        .unwrap_or(now + 86_400_000);
    (midnight - now).max(1_000) as u64
}

pub fn local_day(zone: &str, epoch_ms: i64) -> Day {
    let timestamp = Timestamp::from_millisecond(epoch_ms).unwrap_or(Timestamp::UNIX_EPOCH);
    let datetime = time_zone(zone).to_datetime(timestamp);
    Day::from_ymd(datetime.year() as i32, datetime.month() as u32, datetime.day() as u32)
}

pub fn local_hour(zone: &str, epoch_ms: i64) -> i32 {
    let timestamp = Timestamp::from_millisecond(epoch_ms).unwrap_or(Timestamp::UNIX_EPOCH);
    time_zone(zone).to_datetime(timestamp).hour() as i32
}

#[derive(Clone, Copy)]
struct ServiceDay {
    start_ms: i64,
    has_transition: bool,
}

fn service_day(zone: &str, day: Day) -> ServiceDay {
    static CACHE: OnceLock<Mutex<HashMap<(String, i32), ServiceDay>>> = OnceLock::new();
    let cache = CACHE.get_or_init(Default::default);
    let key = (zone.to_owned(), day.0);
    if let Some(service_day) = cache.lock().unwrap().get(&key) {
        return *service_day;
    }

    let start_ms = local_to_epoch_ms(zone, day, 0);
    let next_start_ms = local_to_epoch_ms(zone, day.add(1), 0);
    let start_local_ms = start_ms + offset_ms(zone, start_ms);
    let has_transition =
        start_local_ms.rem_euclid(86_400_000) != 0 || offset_ms(zone, start_ms) != offset_ms(zone, next_start_ms - 1);
    let service_day = ServiceDay { start_ms, has_transition };

    let mut cache = cache.lock().unwrap();
    if cache.len() >= 8192 {
        cache.clear();
    }
    cache.insert(key, service_day);
    service_day
}

pub fn epoch_ms_from_secs(date: Day, secs: u32, zone: &str) -> i64 {
    let days = (secs / 86400) as i32;
    let day = date.add(days);
    let remainder = secs % 86400;
    let service_day = service_day(zone, day);
    if service_day.has_transition {
        return local_to_epoch_ms(zone, day, remainder);
    }
    service_day.start_ms + remainder as i64 * 1000
}

fn civil_from_ms(local_ms: i64) -> (i32, u32, u32, u32, u32, u32, u32) {
    let day = Day(local_ms.div_euclid(86_400_000) as i32);
    let ms_in_day = local_ms.rem_euclid(86_400_000);
    let (y, m, d) = day.ymd();
    (
        y,
        m,
        d,
        (ms_in_day / 3_600_000) as u32,
        ((ms_in_day / 60_000) % 60) as u32,
        ((ms_in_day / 1000) % 60) as u32,
        (ms_in_day % 1000) as u32,
    )
}

fn format_offset(offset_ms: i64, out: &mut String) {
    let sign = if offset_ms >= 0 { '+' } else { '-' };
    let abs = offset_ms.abs() / 1000;
    out.push(sign);
    out.push_str(&format!("{:02}:{:02}", abs / 3600, (abs % 3600) / 60));
    if abs % 60 != 0 {
        out.push_str(&format!(":{:02}", abs % 60));
    }
}

pub fn fast_format_iso(epoch_ms: i64, offset_ms: i64) -> String {
    let (y, m, d, hh, mm, ss, _) = civil_from_ms(epoch_ms + offset_ms);
    let abs = offset_ms.abs();
    let sign = if offset_ms >= 0 { '+' } else { '-' };
    format!("{y}-{m:02}-{d:02}T{hh:02}:{mm:02}:{ss:02}{sign}{:02}:{:02}", abs / 3_600_000, (abs % 3_600_000) / 60_000)
}

pub fn format_call_time(epoch_ms: i64, stop_zone: Option<&str>, journey_zone: &str) -> String {
    let zone = stop_zone.unwrap_or(journey_zone);
    fast_format_iso(epoch_ms, offset_ms(zone, epoch_ms))
}

fn push_temporal_datetime(local_ms: i64, out: &mut String) {
    let (y, m, d, hh, mm, ss, ms) = civil_from_ms(local_ms);
    out.push_str(&format!("{y:04}-{m:02}-{d:02}T{hh:02}:{mm:02}:{ss:02}"));
    if ms != 0 {
        let fraction = format!("{ms:03}");
        out.push('.');
        out.push_str(fraction.trim_end_matches('0'));
    }
}

pub fn zoned_string(epoch_ms: i64, zone: &str) -> String {
    let offset = offset_ms(zone, epoch_ms);
    let mut out = String::with_capacity(32);
    push_temporal_datetime(epoch_ms + offset, &mut out);
    format_offset(offset, &mut out);
    out
}

pub fn instant_string(epoch_ms: i64) -> String {
    let mut out = String::with_capacity(28);
    push_temporal_datetime(epoch_ms, &mut out);
    out.push('Z');
    out
}

use crate::util::js::js_slice;

pub fn parse_gtfs_time(time: &str) -> f64 {
    let c1 = time.find(':').map(|index| index as i64).unwrap_or(-1);
    let from = (c1 + 1) as usize;
    let c2 = time.get(from..).and_then(|rest| rest.find(':')).map(|index| (index + from) as i64).unwrap_or(-1);
    let h = crate::util::js::js_number(js_slice(time, 0, Some(c1)));
    let m = crate::util::js::js_number(js_slice(time, c1 + 1, Some(c2)));
    let s = crate::util::js::js_number(js_slice(time, c2 + 1, None));
    h * 3600.0 + m * 60.0 + s
}

pub fn guess_start_date(start_secs: u32, at_ms: i64, zone: &str) -> Day {
    let at_date = local_day(zone, at_ms);
    if local_hour(zone, at_ms) < 12 && (start_secs >= 86400 || start_secs % 86400 >= 21 * 3600) {
        return at_date.add(-1);
    }
    at_date
}
