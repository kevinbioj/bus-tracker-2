use std::borrow::Cow;

use crate::departures::StopDeparture;
use crate::equipments::EquipmentFeed;
use crate::http::Auth;
use crate::journeys::journey::{Call, CallStatus, Journey};
use crate::journeys::published::VehicleJourney;
use crate::realtime::rt::{Alert, TripDescriptor, TripUpdate, VehicleDescriptor, VehiclePosition};
use crate::static_gtfs::{Agency, Route, RouteType, StaticGtfs, Stop, StopArea, Trip};

mod aura;
mod bfc;
mod bordeaux;
mod bretagne;
mod caen;
mod corse;
mod cvl;
mod feeds;
mod ge;
mod germany;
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
mod rouen;
pub mod shared;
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
    pub map_fare: Option<Box<dyn Fn(&str) -> Option<String> + Send + Sync>>,
    pub import_all_stops: bool,
    pub always_compute_shape_dist_traveled: bool,
    pub ignore_blocks: bool,
    pub post_load: Option<Box<dyn Fn(&mut StaticGtfs) + Send + Sync>>,
}

#[derive(Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    All,
    VpOnly,
    NoTu,
}

#[derive(Clone, Copy, PartialEq, Eq, serde::Serialize)]
#[serde(rename_all = "UPPERCASE")]
pub enum PassedCallDetection {
    Schedule,
    Vehicle,
}

pub enum ExcludeScheduled {
    Never,
    Always,
    When(Box<dyn Fn(&Route) -> bool + Send + Sync>),
}

pub enum StaleCheck {
    Freshness,
    Zenbus,
    Pysae,
    Cityway,
    Opendatasoft,
}

pub struct RealtimeResource {
    pub href: String,
    pub poll_ms: Option<i64>,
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
    pub realtime_resources: Vec<RealtimeResource>,
    pub license: Option<License>,
    pub equipments: Option<EquipmentFeed>,
    pub publish_unserved_platforms: Option<Box<dyn Fn(&StaticGtfs, &StopArea) -> bool + Send + Sync>>,
    pub gtfs: ImportOptions,
    pub append_trip_update_information: bool,
    pub max_vehicle_position_age_ms: Option<i64>,
    pub allow_trip_guessing: bool,
    pub added_trip_shape_matching: bool,
    pub passed_call_detection: PassedCallDetection,
    pub stop_arrivals: bool,
    pub mode: Mode,
    pub exclude_scheduled: ExcludeScheduled,
    pub get_ahead_time: Option<Box<dyn Fn(Option<&JourneyView>) -> f64 + Send + Sync>>,
    pub get_network_ref: NetworkRefHook,
    pub get_operator_ref: Option<JourneyVehicleHook>,
    pub get_vehicle_ref:
        Option<Box<dyn Fn(Option<&VehicleDescriptor>, Option<&JourneyView>) -> Option<String> + Send + Sync>>,
    pub has_real_vehicles: bool,
    pub get_destination: Option<JourneyVehicleHook>,
    pub get_mission_code: Option<JourneyVehicleHook>,
    pub get_voiture_number: Option<JourneyVehicleHook>,
    pub map_line_ref: Option<Map>,
    pub map_stop_ref: Option<Map>,
    pub map_trip_ref: Option<Map>,
    pub map_trip_update: Option<MapRealtime<TripUpdate>>,
    pub map_vehicle_position: Option<MapRealtime<VehiclePosition>>,
    pub map_alert: Option<MapRealtime<Alert>>,
    pub is_non_commercial_trip_update: Option<Box<dyn Fn(&TripUpdate) -> bool + Send + Sync>>,
    pub is_valid_journey: Option<Box<dyn Fn(&mut VehicleJourney) -> bool + Send + Sync>>,
    pub map_stop_departure: Option<Box<dyn Fn(StopDeparture, &JourneyView) -> StopDeparture + Send + Sync>>,
    pub is_potentially_canceled: Option<Box<dyn Fn(&JourneyView, i64) -> bool + Send + Sync>>,
}

impl SourceOptions {
    pub fn new(id: &'static str, static_href: &str) -> SourceOptions {
        SourceOptions {
            id,
            static_href: static_href.to_owned(),
            stale_check: StaleCheck::Freshness,
            static_auth: None,
            realtime_resources: Vec::new(),
            license: None,
            equipments: None,
            publish_unserved_platforms: None,
            gtfs: ImportOptions::default(),
            append_trip_update_information: false,
            max_vehicle_position_age_ms: None,
            allow_trip_guessing: false,
            added_trip_shape_matching: false,
            passed_call_detection: PassedCallDetection::Schedule,
            stop_arrivals: false,
            mode: Mode::All,
            exclude_scheduled: ExcludeScheduled::Never,
            get_ahead_time: None,
            get_network_ref: Box::new(|_, _, _| None),
            get_operator_ref: None,
            get_vehicle_ref: None,
            has_real_vehicles: true,
            get_destination: None,
            get_mission_code: None,
            get_voiture_number: None,
            map_line_ref: None,
            map_stop_ref: None,
            map_trip_ref: None,
            map_trip_update: None,
            map_vehicle_position: None,
            map_alert: None,
            is_non_commercial_trip_update: None,
            is_valid_journey: None,
            map_stop_departure: None,
            is_potentially_canceled: None,
        }
    }
}

pub struct Configuration {
    pub id: &'static str,
    pub compute_delay_ms: u64,
    pub sources: Vec<SourceOptions>,
}

const CONFIGURATIONS: &[(&str, fn() -> Configuration)] = &[
    ("bordeaux", bordeaux::configuration),
    ("caen", caen::configuration),
    ("germany", germany::configuration),
    ("lemans", lemans::configuration),
    ("lille", lille::configuration),
    ("lyon", lyon::configuration),
    ("macron-bus", macron_bus::configuration),
    ("monaco", monaco::configuration),
    ("montpellier", montpellier::configuration),
    ("nantes", nantes::configuration),
    ("prague", prague::configuration),
    ("region-aura", aura::configuration),
    ("region-bfc", bfc::configuration),
    ("region-bretagne", bretagne::configuration),
    ("region-corse", corse::configuration),
    ("region-cvl", cvl::configuration),
    ("region-ge", ge::configuration),
    ("region-hdf", hdf::configuration),
    ("region-idf", idf::configuration),
    ("region-na", na::configuration),
    ("region-normandie", normandie::configuration),
    ("region-occitanie", occitanie::configuration),
    ("region-outremer", outremer::configuration),
    ("region-paca", paca::configuration),
    ("region-pdl", pdl::configuration),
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
