use super::support::{at, realtime_source};
use crate::data_sources::build_manifest;
use crate::health::{FeedHealths, FeedReading, Health, static_health};
use crate::util::date::Day;
use crate::util::time::TEST_NOW_MS;

const FEED: &str = "https://example.com/trip-updates";

fn read(header_time: &str) -> FeedReading {
    FeedReading::Read { header_timestamp: (at(header_time) / 1000) as u64, empty: false, perishable: true }
}

fn since(status: &'static str, time: &str) -> Option<Health> {
    Some(Health { status, since_ms: Some(at(time)) })
}

fn plain(status: &'static str) -> Option<Health> {
    Some(Health { status, since_ms: None })
}

#[test]
fn reports_a_feed_as_unavailable_only_after_lasting_failures() {
    let mut healths = FeedHealths::default();
    assert_eq!(healths.of(FEED, at("08:00:00")), None);
    healths.record(FEED, read("08:00:00"), at("08:00:00"));
    healths.record(FEED, FeedReading::Failed, at("08:01:00"));
    healths.record(FEED, FeedReading::Failed, at("08:05:59"));
    assert_eq!(healths.of(FEED, at("08:05:59")), plain("OK"));
    assert_eq!(healths.of(FEED, at("08:06:00")), since("UNAVAILABLE", "08:01:00"));
    healths.record(FEED, read("08:06:30"), at("08:06:30"));
    assert_eq!(healths.of(FEED, at("08:06:30")), plain("OK"));
}

#[test]
fn reports_a_feed_whose_header_stops_advancing_as_frozen() {
    let mut healths = FeedHealths::default();
    healths.record(FEED, read("07:00:00"), at("08:00:00"));
    healths.record(FEED, read("07:00:00"), at("08:09:59"));
    assert_eq!(healths.of(FEED, at("08:09:59")), plain("OK"));
    healths.record(FEED, read("07:00:00"), at("08:10:00"));
    assert_eq!(healths.of(FEED, at("08:10:00")), since("FROZEN", "07:00:00"));
    healths.record(FEED, read("07:10:30"), at("08:10:30"));
    assert_eq!(healths.of(FEED, at("08:10:30")), plain("OK"));
}

#[test]
fn never_reports_alerts_empty_or_undated_feeds_as_frozen() {
    let timestamp = (at("07:00:00") / 1000) as u64;
    for (reading, status) in [
        (FeedReading::Read { header_timestamp: timestamp, empty: false, perishable: false }, "OK"),
        (FeedReading::Read { header_timestamp: 0, empty: false, perishable: true }, "OK"),
        (FeedReading::Read { header_timestamp: timestamp, empty: true, perishable: false }, "EMPTY"),
    ] {
        let mut healths = FeedHealths::default();
        healths.record(FEED, reading, at("08:00:00"));
        healths.record(FEED, reading, at("09:00:00"));
        assert_eq!(healths.of(FEED, at("09:00:00")), plain(status));
    }
}

#[test]
fn reports_the_health_of_the_static_feed() {
    let now = at("12:00:00");
    TEST_NOW_MS.with(|cell| cell.set(Some(now)));
    let source = realtime_source(|_| {});
    let mut state = source.state.lock().unwrap();
    assert_eq!(state.gtfs.as_ref().unwrap().last_service_day, Some(Day::from_ymd(2026, 12, 31)));
    assert_eq!(static_health(&state, now), plain("OK"));

    state.static_failing_since = Some(at("11:56:00"));
    assert_eq!(static_health(&state, now), plain("OK"));
    state.static_failing_since = Some(at("11:00:00"));
    assert_eq!(static_health(&state, now), since("UPDATE_FAILED", "11:00:00"));

    state.gtfs.as_mut().unwrap().last_service_day = Some(Day::from_ymd(2026, 5, 17));
    assert_eq!(static_health(&state, now), since("EXPIRED", "00:00:00"));

    state.gtfs = None;
    assert_eq!(static_health(&state, now), since("UNAVAILABLE", "11:00:00"));
    state.static_failing_since = None;
    assert_eq!(static_health(&state, now), None);
}

#[test]
fn publishes_feed_healths_in_the_manifest() {
    let now = at("12:00:00");
    TEST_NOW_MS.with(|cell| cell.set(Some(now)));
    let source = realtime_source(|options| options.realtime_resources = vec![crate::config::shared::rt(FEED)]);
    source.state.lock().unwrap().feed_healths.record(FEED, FeedReading::Failed, at("11:00:00"));
    let manifest = build_manifest("test", &source, now);
    assert_eq!(manifest["staticFeed"]["health"], serde_json::json!({ "status": "OK" }));
    assert_eq!(
        manifest["realtimeFeeds"][0]["health"],
        serde_json::json!({ "status": "UNAVAILABLE", "since": "2026-05-18T11:00:00Z" })
    );
}
