use std::io::Write;
use std::path::PathBuf;
use std::sync::Arc;

use indexmap::IndexMap;

use crate::config::{ImportOptions, SourceOptions};
use crate::geometry::shape::Shape;
use crate::journeys::JourneyKey;
use crate::journeys::compute::{ComputeResult, compute};
use crate::journeys::journey::Journey;
use crate::realtime::feeds::{FeedContents, RealtimeContents};
use crate::realtime::rt::{
    Position, StopTimeEvent, StopTimeUpdate, TripDescriptor, TripModifications, TripUpdate, VehicleDescriptor,
    VehiclePosition,
};
use crate::source::{Gtfs, Source};
use crate::util::date::Day;

pub const DATE: Day = Day::from_ymd(2026, 5, 18);

pub fn at(time: &str) -> i64 {
    format!("2026-05-18T{time}Z").parse::<jiff::Timestamp>().unwrap().as_millisecond()
}

pub fn secs(time: &str) -> i64 {
    at(time) / 1000
}

pub fn zip_of(files: &[(&str, String)]) -> PathBuf {
    static COUNTER: std::sync::atomic::AtomicUsize = std::sync::atomic::AtomicUsize::new(0);
    let id = COUNTER.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
    let path = std::env::temp_dir().join(format!("bt-test-{}-{id}.zip", std::process::id()));
    let mut writer = zip::ZipWriter::new(std::fs::File::create(&path).unwrap());
    let options = zip::write::SimpleFileOptions::default().compression_method(zip::CompressionMethod::Stored);
    for (name, content) in files {
        writer.start_file(*name, options).unwrap();
        writer.write_all(content.as_bytes()).unwrap();
    }
    writer.finish().unwrap();
    path
}

pub fn base_files(
    trips: &str,
    stop_times: &str,
    shapes: &str,
    timezone: &str,
    stops: &str,
) -> Vec<(&'static str, String)> {
    vec![
        ("agency.txt", format!("agency_id,agency_name,agency_url,agency_timezone\nagency,Agency,https://example.com,{timezone}\n")),
        ("routes.txt", "route_id,agency_id,route_short_name,route_type\nline:1,agency,1,3\n".to_owned()),
        (
            "calendar.txt",
            "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\nservice,1,1,1,1,1,1,1,20260101,20261231\n"
                .to_owned(),
        ),
        ("stops.txt", stops.to_owned()),
        ("trips.txt", trips.to_owned()),
        ("stop_times.txt", stop_times.to_owned()),
        ("shapes.txt", shapes.to_owned()),
    ]
}

const STOPS: &str = "stop_id,stop_name,stop_lat,stop_lon,platform_code\nA,A,0,0,1\nB,B,0,0.01,2\nC,C,0,0.02,3\nX,Replacement,0.01,0.01,4\n";
pub const SHAPES: &str = "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence,shape_dist_traveled\nshape:original,0,0,1,0\nshape:original,0,0.01,2,1000\nshape:original,0,0.02,3,2000\n";

pub fn import(files: Vec<(&'static str, String)>, options: &ImportOptions) -> crate::static_gtfs::StaticGtfs {
    let path = zip_of(&files);
    let gtfs = crate::static_gtfs::import::import_gtfs(&path, options, (DATE.add(-1), DATE.add(7))).unwrap();
    let _ = std::fs::remove_file(path);
    gtfs
}

pub fn make_gtfs(options: &ImportOptions) -> crate::static_gtfs::StaticGtfs {
    import(
        base_files(
            "route_id,service_id,trip_id,trip_headsign,direction_id,shape_id\nline:1,service,original,Terminus,0,shape:original\n",
            "trip_id,arrival_time,departure_time,stop_id,stop_sequence,shape_dist_traveled\noriginal,08:00:00,08:00:00,A,1,0\noriginal,08:10:00,08:10:00,B,2,1000\noriginal,08:20:00,08:20:00,C,3,2000\n",
            SHAPES,
            "UTC",
            STOPS,
        ),
        options,
    )
}

pub fn block_gtfs(layover_secs: u32) -> crate::static_gtfs::StaticGtfs {
    let time = |secs: u32| format!("{:02}:{:02}:{:02}", secs / 3600, secs % 3600 / 60, secs % 60);
    let base = 8 * 3600;
    let times = [
        base,
        base + 600,
        base + 1200,
        base + 1200 + layover_secs,
        base + 1800 + layover_secs,
        base + 2400 + layover_secs,
    ];
    let stop_times = format!(
        "trip_id,arrival_time,departure_time,stop_id,stop_sequence,shape_dist_traveled\nt1,{0},{0},A,1,0\nt1,{1},{1},B,2,1000\nt1,{2},{2},C,3,2000\nt2,{3},{3},C,1,0\nt2,{4},{4},B,2,1000\nt2,{5},{5},A,3,2000\n",
        time(times[0]),
        time(times[1]),
        time(times[2]),
        time(times[3]),
        time(times[4]),
        time(times[5]),
    );
    import(
        base_files(
            "route_id,service_id,trip_id,trip_headsign,direction_id,block_id,shape_id\nline:1,service,t1,Terminus C,0,block:1,shape:original\nline:1,service,t2,Terminus A,1,block:1,shape:original\n",
            &stop_times,
            SHAPES,
            "UTC",
            "stop_id,stop_name,stop_lat,stop_lon\nA,A,0,0\nB,B,0,0.01\nC,C,0,0.02\n",
        ),
        &ImportOptions::default(),
    )
}

pub fn options(configure: impl FnOnce(&mut SourceOptions)) -> SourceOptions {
    let mut options = SourceOptions::new("test", "https://example.com/gtfs.zip");
    options.get_network_ref = Box::new(|_, _, _| Some("network".to_owned()));
    configure(&mut options);
    options
}

pub fn source_with(options: SourceOptions, st: crate::static_gtfs::StaticGtfs, scheduled: &[&str]) -> Source {
    let source = Source::new(options);
    let st = Arc::new(st);
    let mut journeys = IndexMap::new();
    for trip_id in scheduled {
        let trip = st.trip_by_id[*trip_id];
        journeys.insert(JourneyKey { date: DATE, trip }, Journey::scheduled(&st, trip, DATE, true).unwrap());
    }
    let last_service_day = st.last_service_day();
    source.state.lock().unwrap().gtfs = Some(Gtfs { st, journeys, imported_at_ms: at("00:00:00"), last_service_day });
    source
}

pub fn scheduled_source(configure: impl FnOnce(&mut SourceOptions)) -> Source {
    let options = options(configure);
    let st = make_gtfs(&options.gtfs);
    source_with(options, st, &["original"])
}

pub fn realtime_source(configure: impl FnOnce(&mut SourceOptions)) -> Source {
    let options = options(configure);
    let st = make_gtfs(&options.gtfs);
    source_with(options, st, &[])
}

pub fn block_source(configure: impl FnOnce(&mut SourceOptions), layover_secs: u32) -> Source {
    source_with(options(configure), block_gtfs(layover_secs), &["t1", "t2"])
}

#[derive(Default)]
pub struct Realtime {
    pub trip_updates: Vec<TripUpdate>,
    pub vehicle_positions: Vec<VehiclePosition>,
    pub trip_modifications: Vec<(String, TripModifications)>,
    pub shapes: Vec<Arc<Shape>>,
    pub stops: Vec<crate::realtime::stop::RealtimeStop>,
    pub failed_feed_count: usize,
}

pub fn cycle_at(source: &Source, time: &str, realtime: Realtime) -> ComputeResult {
    let now = at(time);
    crate::util::time::TEST_NOW_MS.with(|cell| cell.set(Some(now)));
    let contents = RealtimeContents {
        feeds: vec![Arc::new(FeedContents {
            trip_updates: realtime.trip_updates,
            vehicle_positions: realtime.vehicle_positions,
            trip_modifications: realtime.trip_modifications,
            alerts: Vec::new(),
            shapes: realtime.shapes,
            stops: realtime.stops,
        })],
        failed_feed_count: realtime.failed_feed_count,
        observed: Vec::new(),
        readings: Vec::new(),
    };
    let mut state = source.state.lock().unwrap();
    compute(source, &mut state, contents, now, 0)
}

pub fn descriptor(trip_id: &str) -> TripDescriptor {
    TripDescriptor {
        trip_id: Some(trip_id.to_owned()),
        route_id: Some("line:1".to_owned()),
        start_date: Some("2026-05-18".to_owned()),
        ..Default::default()
    }
}

pub fn vehicle(id: &str) -> Option<VehicleDescriptor> {
    Some(VehicleDescriptor { id: Some(id.to_owned()), ..Default::default() })
}

pub fn delay_update(stop_id: &str, sequence: u32, delay: i32) -> StopTimeUpdate {
    StopTimeUpdate {
        stop_id: Some(stop_id.to_owned()),
        stop_sequence: Some(sequence),
        arrival: Some(StopTimeEvent { delay: Some(delay), time: None }),
        departure: Some(StopTimeEvent { delay: Some(delay), time: None }),
        ..Default::default()
    }
}

pub fn time_update(stop_id: &str, sequence: u32, arrival: Option<&str>, departure: Option<&str>) -> StopTimeUpdate {
    StopTimeUpdate {
        stop_id: Some(stop_id.to_owned()),
        stop_sequence: Some(sequence),
        arrival: arrival.map(|time| StopTimeEvent { delay: None, time: Some(secs(time)) }),
        departure: departure.map(|time| StopTimeEvent { delay: None, time: Some(secs(time)) }),
        ..Default::default()
    }
}

pub fn delayed_trip_update(delay_seconds: i32) -> TripUpdate {
    TripUpdate {
        timestamp: Some(secs("08:05:00") as u64),
        trip: descriptor("original"),
        vehicle: vehicle("vehicle:1"),
        stop_time_update: vec![delay_update("B", 2, delay_seconds)],
        ..Default::default()
    }
}

pub fn skipped_trip_update(time: &str) -> TripUpdate {
    TripUpdate {
        timestamp: Some(secs(time) as u64),
        trip: descriptor("original"),
        stop_time_update: vec![StopTimeUpdate {
            stop_id: Some("B".to_owned()),
            stop_sequence: Some(2),
            schedule_relationship: Some(crate::realtime::rt::stop_relationship::SKIPPED),
            ..Default::default()
        }],
        ..Default::default()
    }
}

pub fn vehicle_position(time: &str, longitude: f32) -> VehiclePosition {
    VehiclePosition {
        timestamp: Some(secs(time) as u64),
        trip: Some(descriptor("original")),
        vehicle: vehicle("vehicle:1"),
        position: Some(Position { latitude: 0.0, longitude, bearing: None }),
        ..Default::default()
    }
}

pub fn calls_of(result: &ComputeResult) -> Vec<String> {
    result.journeys[0]
        .calls
        .as_ref()
        .unwrap()
        .iter()
        .map(|call| format!("{}:{}", call.stop_name, call.call_status))
        .collect()
}

pub fn status_of_b(result: &ComputeResult) -> Option<&'static str> {
    result
        .journeys
        .first()?
        .calls
        .as_ref()?
        .iter()
        .find(|call| call.stop_ref.ends_with(":B"))
        .map(|call| call.call_status)
}

pub fn journey_refs(result: &ComputeResult) -> Vec<String> {
    result.journeys.iter().map(|journey| journey.journey_ref.clone().unwrap_or_default()).collect()
}

pub fn journey_of(source: &Source, trip_id: &str) -> (bool, i64) {
    let state = source.state.lock().unwrap();
    let gtfs = state.gtfs.as_ref().unwrap();
    let trip = gtfs.st.trip_by_id[trip_id];
    let journey = &gtfs.journeys[&JourneyKey { date: DATE, trip }];
    (journey.has_realtime(), journey.last_call_departure_ms)
}

pub fn journey_count(source: &Source) -> usize {
    source.state.lock().unwrap().gtfs.as_ref().unwrap().journeys.len()
}
