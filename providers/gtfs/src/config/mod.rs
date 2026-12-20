#![allow(dead_code)]

use std::borrow::Cow;

use crate::jobs::stop_departures::StopDeparture;
use crate::jobs::vehicle_journey::VehicleJourney;
use crate::model::gtfs::{Agency, Route, RouteType, StaticGtfs, Stop, StopArea, Trip};
use crate::model::journey::{Call, CallStatus, Journey};
use crate::model::rt::{Alert, TripDescriptor, TripModifications, TripUpdate, VehicleDescriptor, VehiclePosition};

mod aura;
mod bfc;
mod bordeaux;
mod bretagne;
mod caen;
mod corse;
mod cvl;
mod ge;
mod hdf;
mod idf;
mod lemans;
mod lille;
mod lyon;
mod macron_bus;
mod monaco;
mod montpellier;
mod na;
mod nantes;
mod normandie;
mod occitanie;
mod outremer;
mod paca;
mod pdl;
mod prague;
mod renfe;
mod rouen;
pub mod shared;
pub mod siri_lite;
mod sncf;
mod toulouse;

pub struct JourneyView<'a> {
    pub gtfs: &'a StaticGtfs,
    pub journey: &'a Journey,
}

impl JourneyView<'_> {
    pub fn trip(&self) -> &Trip {
        self.gtfs.trip(self.journey.trip)
    }

    pub fn trip_id(&self) -> &str {
        &self.trip().id
    }

    pub fn agency(&self) -> &Agency {
        &self.gtfs.agencies[self.route().agency as usize]
    }

    pub fn agency_id(&self) -> &str {
        &self.agency().id
    }

    pub fn agency_name(&self) -> &str {
        &self.agency().name
    }

    pub fn route_type(&self) -> RouteType {
        self.route().route_type
    }

    pub fn calls(&self) -> Cow<'_, [Call]> {
        self.journey.calls_snapshot(self.gtfs)
    }

    pub fn stop(&self, call: &Call) -> &Stop {
        self.gtfs.stop(call.stop)
    }

    pub fn stop_name(&self, call: &Call) -> String {
        self.gtfs.stop(call.stop).name.to_string()
    }

    pub fn route(&self) -> &Route {
        self.gtfs.route_of(self.trip())
    }

    pub fn headsign(&self) -> Option<&str> {
        self.trip().headsign.as_deref()
    }

    pub fn block(&self) -> Option<&str> {
        self.trip().block.as_deref()
    }

    pub fn short_name(&self) -> Option<&str> {
        self.trip().short_name.as_deref()
    }

    pub fn vehicle_descriptor(&self) -> Option<&VehicleDescriptor> {
        self.journey.vehicle_descriptor()
    }

    pub fn last_vehicle_position_at_ms(&self) -> Option<i64> {
        self.journey.last_vehicle_position_at_ms()
    }

    pub fn origin_departure_ms(&self) -> i64 {
        self.journey.origin_departure_ms(self.gtfs)
    }

    pub fn last_served_stop_name(&self) -> Option<String> {
        self.calls().iter().rev().find(|call| call.status != CallStatus::Skipped).map(|call| self.stop_name(call))
    }

    pub fn last_stop_name(&self) -> Option<String> {
        self.calls().last().map(|call| self.stop_name(call))
    }
}

pub struct TripFilterView<'a> {
    pub trip: &'a mut Trip,
    pub route: &'a Route,
    pub agency_id: &'a mut Box<str>,
    pub agency_name: &'a str,
}

pub struct PotentiallyCanceledContext<'a> {
    pub journey: &'a JourneyView<'a>,
    pub call: Option<&'a Call>,
    pub stop: &'a Stop,
    pub now_ms: i64,
    pub aimed_time_ms: i64,
    pub expected_time_ms: Option<i64>,
}

pub type Map = Box<dyn Fn(&str) -> String + Send + Sync>;
pub type MapRealtime<T> = Box<dyn Fn(T, &StaticGtfs) -> Option<T> + Send + Sync>;
pub type JourneyVehicleHook =
    Box<dyn Fn(Option<&JourneyView>, Option<&VehicleDescriptor>) -> Option<String> + Send + Sync>;
pub type NetworkRefHook = Box<
    dyn Fn(Option<&JourneyView>, Option<&VehicleDescriptor>, Option<&TripDescriptor>) -> Option<String> + Send + Sync,
>;

#[derive(Default)]
pub struct ImportOptions {
    pub filter_trips: Option<Box<dyn Fn(&mut TripFilterView) -> bool + Send + Sync>>,
    pub map_trip_id: Option<Map>,
    pub map_stop_id: Option<Map>,
    pub map_route_id: Option<Map>,
    pub map_time: Option<Map>,
    pub import_all_stops: bool,
    pub ignore_shapes: bool,
    pub always_compute_shape_dist_traveled: bool,
    pub ignore_blocks: bool,
    pub post_load: Option<Box<dyn Fn(&mut StaticGtfs) + Send + Sync>>,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    All,
    VpOnly,
    VpTu,
    NoTu,
}

pub enum ExcludeScheduled {
    Never,
    Always,
    When(Box<dyn Fn(&Trip, &Route) -> bool + Send + Sync>),
}

pub enum StopArrivals {
    None,
    All,
    When(Box<dyn Fn(&Route) -> bool + Send + Sync>),
}

pub enum StaleCheck {
    Freshness,
    Zenbus,
    Pysae,
}

#[derive(Clone)]
pub enum Auth {
    Basic { username: Option<String>, password: Option<String> },
    Header { name: String, value: String },
}

impl Auth {
    pub fn headers(&self) -> Vec<(String, String)> {
        use base64::Engine;
        match self {
            Auth::Basic { username, password } => {
                let credentials =
                    format!("{}:{}", username.as_deref().unwrap_or(""), password.as_deref().unwrap_or(""));
                vec![(
                    "Authorization".to_owned(),
                    format!("Basic {}", base64::engine::general_purpose::STANDARD.encode(credentials)),
                )]
            }
            Auth::Header { name, value } => vec![(name.clone(), value.clone())],
        }
    }
}

pub struct RealtimeResource {
    pub href: String,
    pub poll_ms: Option<i64>,
}

impl RealtimeResource {
    pub fn new(href: &str) -> RealtimeResource {
        RealtimeResource { href: href.to_owned(), poll_ms: None }
    }

    pub fn polled(href: &str, poll_ms: i64) -> RealtimeResource {
        RealtimeResource { href: href.to_owned(), poll_ms: Some(poll_ms) }
    }
}

#[derive(Clone)]
pub struct License {
    pub name: String,
    pub url: Option<String>,
}

pub struct SourceOptions {
    pub id: &'static str,
    pub static_href: String,
    pub stale_check: StaleCheck,
    pub static_auth: Option<Auth>,
    pub realtime_auth: Option<Auth>,
    pub realtime_resources: Vec<RealtimeResource>,
    pub license: Option<License>,
    pub publish_unserved_platforms: Option<Box<dyn Fn(&StaticGtfs, &StopArea) -> bool + Send + Sync>>,
    pub gtfs: ImportOptions,
    pub append_trip_update_information: bool,
    pub trip_update_ttl_ms: Option<i64>,
    pub max_vehicle_position_age_ms: Option<i64>,
    pub snap_vehicle_positions_to_shape: bool,
    pub allow_trip_guessing: bool,
    pub added_trip_shape_matching: bool,
    pub disable_route_paths: bool,
    pub passed_call_detection: Option<&'static str>,
    pub stop_arrivals: StopArrivals,
    pub mode: Mode,
    pub exclude_scheduled: ExcludeScheduled,
    pub get_ahead_time: Option<Box<dyn Fn(Option<&JourneyView>) -> f64 + Send + Sync>>,
    pub get_network_ref: NetworkRefHook,
    pub get_operator_ref: Option<JourneyVehicleHook>,
    pub get_vehicle_ref:
        Option<Box<dyn Fn(Option<&VehicleDescriptor>, Option<&JourneyView>) -> Option<String> + Send + Sync>>,
    pub has_real_vehicles: Option<bool>,
    pub get_destination: Option<JourneyVehicleHook>,
    pub get_mission_code: Option<JourneyVehicleHook>,
    pub get_voiture_number: Option<JourneyVehicleHook>,
    pub map_line_ref: Option<Map>,
    pub map_stop_ref: Option<Map>,
    pub map_trip_ref: Option<Map>,
    pub map_trip_update: Option<MapRealtime<TripUpdate>>,
    pub map_vehicle_position: Option<MapRealtime<VehiclePosition>>,
    pub map_trip_modifications: Option<MapRealtime<TripModifications>>,
    pub map_alert: Option<MapRealtime<Alert>>,
    pub is_non_commercial_trip_update: Option<Box<dyn Fn(&TripUpdate) -> bool + Send + Sync>>,
    pub is_valid_journey: Option<Box<dyn Fn(&mut VehicleJourney) -> bool + Send + Sync>>,
    pub map_stop_departure: Option<Box<dyn Fn(StopDeparture, &JourneyView) -> StopDeparture + Send + Sync>>,
    pub filter_stop_departure: Option<Box<dyn Fn(&StopDeparture, &JourneyView) -> bool + Send + Sync>>,
    pub is_potentially_canceled: Option<Box<dyn Fn(&PotentiallyCanceledContext) -> bool + Send + Sync>>,
}

impl SourceOptions {
    pub fn new(id: &'static str, static_href: &str) -> SourceOptions {
        SourceOptions {
            id,
            static_href: static_href.to_owned(),
            stale_check: StaleCheck::Freshness,
            static_auth: None,
            realtime_auth: None,
            realtime_resources: Vec::new(),
            license: None,
            publish_unserved_platforms: None,
            gtfs: ImportOptions::default(),
            append_trip_update_information: false,
            trip_update_ttl_ms: None,
            max_vehicle_position_age_ms: None,
            snap_vehicle_positions_to_shape: true,
            allow_trip_guessing: false,
            added_trip_shape_matching: false,
            disable_route_paths: false,
            passed_call_detection: None,
            stop_arrivals: StopArrivals::None,
            mode: Mode::All,
            exclude_scheduled: ExcludeScheduled::Never,
            get_ahead_time: None,
            get_network_ref: Box::new(|_, _, _| None),
            get_operator_ref: None,
            get_vehicle_ref: None,
            has_real_vehicles: None,
            get_destination: None,
            get_mission_code: None,
            get_voiture_number: None,
            map_line_ref: None,
            map_stop_ref: None,
            map_trip_ref: None,
            map_trip_update: None,
            map_vehicle_position: None,
            map_trip_modifications: None,
            map_alert: None,
            is_non_commercial_trip_update: None,
            is_valid_journey: None,
            map_stop_departure: None,
            filter_stop_departure: None,
            is_potentially_canceled: None,
        }
    }
}

pub struct Configuration {
    pub id: &'static str,
    pub compute_delay_ms: u64,
    pub compute_concurrency: usize,
    pub compute_timeout_ms: Option<u64>,
    pub sources: Vec<SourceOptions>,
}

const CONFIGURATIONS: &[(&str, fn() -> Configuration)] = &[
    ("bordeaux", bordeaux::configuration),
    ("caen", caen::configuration),
    ("lemans", lemans::configuration),
    ("lille", lille::configuration),
    ("lyon", lyon::configuration),
    ("macron-bus", macron_bus::configuration),
    ("monaco", monaco::configuration),
    ("montpellier", montpellier::configuration),
    ("nantes", nantes::configuration),
    ("prague", prague::configuration),
    ("region-aura", aura::load),
    ("region-bfc", bfc::load),
    ("region-bretagne", bretagne::load),
    ("region-corse", corse::load),
    ("region-cvl", cvl::load),
    ("region-ge", ge::load),
    ("region-hdf", hdf::load),
    ("region-idf", idf::configuration),
    ("region-na", na::load),
    ("region-normandie", normandie::load),
    ("region-occitanie", occitanie::load),
    ("region-outremer", outremer::load),
    ("region-paca", paca::load),
    ("region-pdl", pdl::load),
    ("renfe", renfe::configuration),
    ("rouen", rouen::configuration),
    ("sncf", sncf::configuration),
    ("toulouse", toulouse::configuration),
];

pub fn load(id: &str) -> Option<Configuration> {
    CONFIGURATIONS.iter().find(|(name, _)| *name == id).map(|(_, configuration)| configuration())
}

pub fn available() -> Vec<&'static str> {
    CONFIGURATIONS.iter().map(|(name, _)| *name).collect()
}

fn hooks_of(source: &SourceOptions) -> Vec<&'static str> {
    [
        ("getAheadTime", source.get_ahead_time.is_some()),
        ("getOperatorRef", source.get_operator_ref.is_some()),
        ("getVehicleRef", source.get_vehicle_ref.is_some()),
        ("getDestination", source.get_destination.is_some()),
        ("getMissionCode", source.get_mission_code.is_some()),
        ("getVoitureNumber", source.get_voiture_number.is_some()),
        ("mapLineRef", source.map_line_ref.is_some()),
        ("mapStopRef", source.map_stop_ref.is_some()),
        ("mapTripRef", source.map_trip_ref.is_some()),
        ("mapTripUpdate", source.map_trip_update.is_some()),
        ("mapVehiclePosition", source.map_vehicle_position.is_some()),
        ("mapAlert", source.map_alert.is_some()),
        ("isNonCommercialTripUpdate", source.is_non_commercial_trip_update.is_some()),
        ("isValidJourney", source.is_valid_journey.is_some()),
        ("mapStopDeparture", source.map_stop_departure.is_some()),
        ("isPotentiallyCanceled", source.is_potentially_canceled.is_some()),
        ("publishUnservedPlatforms", source.publish_unserved_platforms.is_some()),
    ]
    .into_iter()
    .filter(|(_, present)| *present)
    .map(|(name, _)| name)
    .collect()
}

pub fn describe(configuration: &Configuration) -> String {
    let sources: Vec<serde_json::Value> = configuration
        .sources
        .iter()
        .map(|source| {
            serde_json::json!({
                "id": source.id,
                "staticResourceHref": source.static_href,
                "realtime": source.realtime_resources.iter().map(|resource| serde_json::json!({"href": resource.href, "pollMs": resource.poll_ms})).collect::<Vec<_>>(),
                "license": source.license.as_ref().map(|license| serde_json::json!({"name": license.name, "url": license.url})),
                "mode": match source.mode { Mode::All => "ALL", Mode::VpOnly => "VP-ONLY", Mode::VpTu => "VP+TU", Mode::NoTu => "NO-TU" },
                "excludeScheduled": match source.exclude_scheduled { ExcludeScheduled::Never => serde_json::json!(false), ExcludeScheduled::Always => serde_json::json!(true), ExcludeScheduled::When(_) => serde_json::json!("fn") },
                "stale": match source.stale_check { StaleCheck::Freshness => "freshness", StaleCheck::Zenbus => "zenbus", StaleCheck::Pysae => "pysae" },
                "staticAuth": source.static_auth.is_some(),
                "appendTripUpdateInformation": source.append_trip_update_information,
                "maxVehiclePositionAgeMs": source.max_vehicle_position_age_ms,
                "allowTripGuessing": source.allow_trip_guessing,
                "addedTripShapeMatching": source.added_trip_shape_matching,
                "passedCallDetection": source.passed_call_detection,
                "stopArrivals": match source.stop_arrivals { StopArrivals::None => serde_json::json!(null), StopArrivals::All => serde_json::json!(true), StopArrivals::When(_) => serde_json::json!("fn") },
                "hasRealVehicles": source.has_real_vehicles,
                "gtfs": {
                    "filterTrips": source.gtfs.filter_trips.is_some(),
                    "mapTripId": source.gtfs.map_trip_id.is_some(),
                    "mapStopId": source.gtfs.map_stop_id.is_some(),
                    "mapRouteId": source.gtfs.map_route_id.is_some(),
                    "mapTime": source.gtfs.map_time.is_some(),
                    "importAllStops": source.gtfs.import_all_stops,
                    "computeShapeDistTraveled": source.gtfs.always_compute_shape_dist_traveled,
                    "ignoreBlocks": source.gtfs.ignore_blocks,
                    "postLoad": source.gtfs.post_load.is_some(),
                },
                "hooks": hooks_of(source),
            })
        })
        .collect();
    serde_json::to_string_pretty(&serde_json::json!({
        "id": configuration.id,
        "computeDelayMs": configuration.compute_delay_ms,
        "sources": sources,
    }))
    .unwrap()
}
