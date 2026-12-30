pub mod fares;
pub mod import;
pub mod resource;
pub mod stop_index;
pub mod stop_time_store;

use std::collections::HashMap;
use std::sync::Arc;

use indexmap::IndexMap;

use crate::geometry::shape::Shape;
use crate::static_gtfs::fares::Fares;
use crate::static_gtfs::stop_index::StopIndex;
use crate::static_gtfs::stop_time_store::StopTimeStore;
use crate::util::date::Day;

pub struct Agency {
    pub id: Box<str>,
    pub name: Arc<str>,
    pub time_zone: Arc<str>,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum RouteType {
    Tramway,
    Subway,
    Rail,
    Bus,
    Ferry,
    Gondola,
    Funicular,
    Trolley,
    Coach,
    Unknown,
}

impl RouteType {
    pub fn as_str(self) -> &'static str {
        match self {
            RouteType::Tramway => "TRAMWAY",
            RouteType::Subway => "SUBWAY",
            RouteType::Rail => "RAIL",
            RouteType::Bus => "BUS",
            RouteType::Ferry => "FERRY",
            RouteType::Gondola => "GONDOLA",
            RouteType::Funicular => "FUNICULAR",
            RouteType::Trolley => "TROLLEY",
            RouteType::Coach => "COACH",
            RouteType::Unknown => "UNKNOWN",
        }
    }

    pub fn parse(value: &str) -> RouteType {
        let route_type = value.trim();
        match route_type {
            "0" | "5" => return RouteType::Tramway,
            "1" | "12" => return RouteType::Subway,
            "2" => return RouteType::Rail,
            "3" => return RouteType::Bus,
            "4" => return RouteType::Ferry,
            "6" => return RouteType::Gondola,
            "7" => return RouteType::Funicular,
            "11" => return RouteType::Trolley,
            "700" => return RouteType::Coach,
            _ => {}
        }
        let code = crate::util::js::js_number(route_type);
        if !code.is_finite() || code.fract() != 0.0 || code < 100.0 {
            return RouteType::Unknown;
        }
        match (code / 100.0).floor() as i64 {
            1 | 3 => RouteType::Rail,
            2 => RouteType::Coach,
            4..=6 => RouteType::Subway,
            7 | 15 => RouteType::Bus,
            8 => RouteType::Trolley,
            9 => RouteType::Tramway,
            10 | 12 => RouteType::Ferry,
            13 => RouteType::Gondola,
            14 => RouteType::Funicular,
            _ => RouteType::Unknown,
        }
    }
}

pub struct Route {
    pub id: Arc<str>,
    pub agency: u32,
    pub name: Arc<str>,
    pub route_type: RouteType,
    pub color: Box<str>,
    pub text_color: Box<str>,
}

pub struct Stop {
    pub id: Arc<str>,
    pub name: Arc<str>,
    pub latitude: f64,
    pub longitude: f64,
    pub platform_code: Option<Arc<str>>,
    pub time_zone: Option<Arc<str>>,
    pub parent_station_id: Option<Arc<str>>,
    pub wheelchair_boarding: Option<bool>,
    pub code: Option<Box<str>>,
}

pub struct Station {
    pub id: Arc<str>,
    pub name: Arc<str>,
    pub code: Option<Box<str>>,
    pub platforms: Vec<u32>,
}

#[derive(Clone)]
pub struct StopArea {
    pub id: Arc<str>,
    pub name: Arc<str>,
    pub code: Option<Box<str>>,
    pub latitude: f64,
    pub longitude: f64,
    pub stops: Vec<u32>,
}

pub struct Service {
    pub days: [bool; 7],
    pub starts_on: Day,
    pub ends_on: Day,
    pub excluded: Vec<Day>,
    pub included: Vec<Day>,
}

impl Service {
    pub fn empty() -> Service {
        Service {
            days: [false; 7],
            starts_on: Day::from_ymd(2002, 6, 11),
            ends_on: Day::from_ymd(2099, 12, 31),
            excluded: Vec::new(),
            included: Vec::new(),
        }
    }

    pub fn runs_on(&self, date: Day) -> bool {
        if self.included.contains(&date) {
            return true;
        }
        if self.excluded.contains(&date) {
            return false;
        }
        if date < self.starts_on || date > self.ends_on {
            return false;
        }
        self.days[date.weekday_from_monday()]
    }

    pub fn last_day(&self) -> Option<Day> {
        let regular = (self.days.contains(&true) && self.starts_on <= self.ends_on).then_some(self.ends_on);
        regular.max(self.included.iter().max().copied())
    }

    pub fn runs_on_or_after(&self, date: Day) -> bool {
        if self.included.iter().any(|included| *included >= date) {
            return true;
        }
        if !self.days.contains(&true) {
            return false;
        }
        let mut current = if date < self.starts_on { self.starts_on } else { date };
        while current <= self.ends_on {
            if self.runs_on(current) {
                return true;
            }
            current = current.add(1);
        }
        false
    }
}

pub struct Trip {
    pub id: Arc<str>,
    pub route: u32,
    pub service: u32,
    pub direction: u8,
    pub headsign: Option<Arc<str>>,
    pub block: Option<Arc<str>>,
    pub shape: Option<u32>,
    pub wheelchair_accessible: Option<bool>,
    pub bikes_allowed: Option<bool>,
    pub short_name: Option<Arc<str>>,
}

pub struct StaticGtfs {
    pub agencies: Vec<Agency>,
    pub routes: Vec<Route>,
    pub route_by_id: HashMap<Arc<str>, u32>,
    pub stops: Vec<Stop>,
    pub stop_by_id: HashMap<Arc<str>, u32>,
    pub stop_areas: IndexMap<Arc<str>, StopArea>,
    pub stop_index: StopIndex,
    pub services: Vec<Service>,
    pub trips: Vec<Trip>,
    pub trip_by_id: IndexMap<Arc<str>, u32>,
    pub trip_valid: Vec<bool>,
    pub shapes: Vec<Arc<Shape>>,
    pub shape_index: HashMap<Arc<str>, u32>,
    pub area_of_stop: Vec<Option<u32>>,
    pub store: StopTimeStore,
    pub fares: Option<Fares>,
    pub block_trips: HashMap<Arc<str>, Vec<u32>>,
    pub service_window: Option<(Day, Day)>,
    pub trip_ref_index: std::sync::OnceLock<HashMap<String, u32>>,
    pub route_trips: std::sync::OnceLock<HashMap<Arc<str>, Vec<u32>>>,
    pub realtime_stops: boxcar::Vec<Stop>,
    pub realtime_stop_index: std::sync::Mutex<HashMap<String, (crate::realtime::stop::RealtimeStop, u32)>>,
}

impl StaticGtfs {
    pub fn trip(&self, idx: u32) -> &Trip {
        &self.trips[idx as usize]
    }

    pub fn route_of(&self, trip: &Trip) -> &Route {
        &self.routes[trip.route as usize]
    }

    pub fn service_of(&self, trip: &Trip) -> &Service {
        &self.services[trip.service as usize]
    }

    pub fn time_zone_of(&self, trip: &Trip) -> &str {
        &self.agencies[self.routes[trip.route as usize].agency as usize].time_zone
    }

    pub fn shape_by_id(&self, id: &str) -> Option<&Arc<Shape>> {
        self.shape_index.get(id).map(|&index| &self.shapes[index as usize])
    }

    pub fn shape_of(&self, trip: &Trip) -> Option<&Arc<Shape>> {
        trip.shape.map(|shape| &self.shapes[shape as usize])
    }

    pub fn stop(&self, idx: u32) -> &Stop {
        match self.stops.get(idx as usize) {
            Some(stop) => stop,
            None => &self.realtime_stops[idx as usize - self.stops.len()],
        }
    }

    pub fn is_static_stop(&self, idx: u32) -> bool {
        (idx as usize) < self.stops.len()
    }

    pub fn area_of(&self, stop: u32) -> Option<u32> {
        self.area_of_stop.get(stop as usize).copied().flatten()
    }

    pub fn resolve_stop(
        &self,
        id: Option<&str>,
        realtime: &IndexMap<String, crate::realtime::stop::RealtimeStop>,
    ) -> Option<u32> {
        let id = id?;
        if let Some(&stop) = self.stop_by_id.get(id) {
            return Some(stop);
        }
        let declared = realtime.get(id)?;
        let mut index = self.realtime_stop_index.lock().unwrap();
        if let Some((known, stop)) = index.get(id)
            && known == declared
        {
            return Some(*stop);
        }
        let stop = (self.stops.len() + self.realtime_stops.push(declared.to_stop())) as u32;
        index.insert(id.to_owned(), (declared.clone(), stop));
        Some(stop)
    }

    pub fn last_service_day(&self) -> Option<Day> {
        self.services.iter().filter_map(Service::last_day).max()
    }

    pub fn first_arrival_secs(&self, trip: u32) -> u32 {
        self.store.trip_first_arrival_secs[trip as usize]
    }

    pub fn first_departure_secs(&self, trip: u32) -> u32 {
        self.store.departure_secs[self.store.trip_start[trip as usize] as usize]
    }

    pub fn last_arrival_secs(&self, trip: u32) -> u32 {
        self.store.trip_last_arrival_secs[trip as usize]
    }

    pub fn last_departure_secs(&self, trip: u32) -> u32 {
        self.store.trip_last_departure_secs[trip as usize]
    }

    pub fn stop_time_start(&self, trip: u32) -> u32 {
        self.store.trip_start[trip as usize]
    }

    pub fn stop_time_count(&self, trip: u32) -> u32 {
        self.store.trip_count[trip as usize]
    }

    pub fn index_blocks(&mut self) {
        let mut block_trips: HashMap<Arc<str>, Vec<u32>> = HashMap::new();
        for &trip in self.trip_by_id.values() {
            if let Some(block) = &self.trips[trip as usize].block {
                block_trips.entry(block.clone()).or_default().push(trip);
            }
        }
        for list in block_trips.values_mut() {
            list.sort_by_key(|&trip| self.store.trip_first_arrival_secs[trip as usize]);
        }
        self.block_trips = block_trips;
    }

    pub fn trips_of_route(&self, route_id: &str) -> &[u32] {
        let index = self.route_trips.get_or_init(|| {
            let mut index: HashMap<Arc<str>, Vec<u32>> = HashMap::new();
            for &trip in self.trip_by_id.values() {
                index.entry(self.route_of(&self.trips[trip as usize]).id.clone()).or_default().push(trip);
            }
            index
        });
        index.get(route_id).map(Vec::as_slice).unwrap_or_default()
    }

    pub fn route_by(&self, id: &str) -> Option<&Route> {
        self.route_by_id.get(id).map(|&route| &self.routes[route as usize])
    }

    pub fn add_stop(&mut self, stop: Stop) {
        self.stop_by_id.insert(stop.id.clone(), self.stops.len() as u32);
        self.stops.push(stop);
        self.area_of_stop.push(None);
    }

    pub fn rename_trips(&mut self, rename: impl Fn(&str) -> String) {
        let entries: Vec<(Arc<str>, u32)> = self.trip_by_id.iter().map(|(id, &trip)| (id.clone(), trip)).collect();
        for (old_id, trip) in entries {
            let new_id: Arc<str> = Arc::from(rename(&old_id));
            self.trips[trip as usize].id = new_id.clone();
            self.trip_by_id.shift_remove(&old_id);
            self.trip_by_id.insert(new_id, trip);
        }
    }

    pub fn valid_trips(&self) -> impl Iterator<Item = u32> + '_ {
        self.trip_by_id.values().copied()
    }
}
