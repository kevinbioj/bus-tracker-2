mod csv_reader;
mod fares;
mod group_stop_areas;

use std::collections::{HashMap, HashSet};
use std::fs::File;
use std::path::Path;
use std::sync::Arc;

use anyhow::{Result, anyhow, bail};
use indexmap::IndexMap;
use zip::ZipArchive;

use crate::config::{ImportOptions, TripFilterView};
use crate::geometry::distance;
use crate::geometry::shape::Shape;
use crate::static_gtfs::stop_index::build_stop_index;
use crate::static_gtfs::stop_time_store::{
    DRIVER_PICKUP, NO_DROP_OFF, NO_PICKUP, PHONE_PICKUP, StopTimeColumns, StopTimeStore,
};
use crate::static_gtfs::{Agency, Route, RouteType, Service, StaticGtfs, Station, Stop, Trip};
use crate::util::date::Day;
use crate::util::js::{js_number, to_uint32};
use crate::util::log;
use crate::util::time::parse_gtfs_time;
use csv_reader::{has_file, read_csv};

#[derive(Default)]
struct Interner {
    pool: HashSet<Arc<str>>,
}

impl Interner {
    fn intern(&mut self, value: &str) -> Arc<str> {
        if let Some(existing) = self.pool.get(value) {
            return existing.clone();
        }
        let interned: Arc<str> = Arc::from(value);
        self.pool.insert(interned.clone());
        interned
    }
}

fn parse_availability(value: Option<&str>) -> Option<bool> {
    match value {
        Some("1") => Some(true),
        Some("2") => Some(false),
        _ => None,
    }
}

fn js_truthy_number(value: &str) -> bool {
    let number = js_number(value);
    number != 0.0 && !number.is_nan()
}

fn parse_date(value: &str) -> Result<Day> {
    Day::parse(value.trim()).ok_or_else(|| anyhow!("Invalid date '{value}'"))
}

fn mapped(map: &Option<Box<dyn Fn(&str) -> String + Send + Sync>>, value: &str) -> String {
    match map {
        Some(map) => map(value),
        None => value.to_owned(),
    }
}

pub fn import_gtfs(archive_path: &Path, options: &ImportOptions, service_window: (Day, Day)) -> Result<StaticGtfs> {
    let mut archive = ZipArchive::new(File::open(archive_path)?)?;
    let mut text = Interner::default();

    let mut agencies: Vec<Agency> = Vec::new();
    let mut agency_by_id: HashMap<Option<String>, u32> = HashMap::new();
    read_csv(&mut archive, "agency.txt", |row| {
        let id = row.get("agency_id").map(|id| id.into_owned());
        let agency = Agency {
            id: id.clone().unwrap_or_default().into_boxed_str(),
            name: text.intern(&row.get("agency_name").unwrap_or_default()),
            time_zone: text.intern(&row.required("agency_timezone")),
        };
        match agency_by_id.get(&id) {
            Some(&index) => agencies[index as usize] = agency,
            None => {
                agency_by_id.insert(id, agencies.len() as u32);
                agencies.push(agency);
            }
        }
        Ok(())
    })?;

    let mut services: Vec<Service> = Vec::new();
    let mut service_by_id: HashMap<String, u32> = HashMap::new();
    if has_file(&mut archive, "calendar.txt") {
        read_csv(&mut archive, "calendar.txt", |row| {
            let days = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]
                .map(|day| js_truthy_number(&row.required(day)));
            let service = Service {
                days,
                starts_on: parse_date(&row.required("start_date"))?,
                ends_on: parse_date(&row.required("end_date"))?,
                excluded: Vec::new(),
                included: Vec::new(),
            };
            let id = row.required("service_id").into_owned();
            match service_by_id.get(&id) {
                Some(&index) => services[index as usize] = service,
                None => {
                    service_by_id.insert(id, services.len() as u32);
                    services.push(service);
                }
            }
            Ok(())
        })?;
    }
    if has_file(&mut archive, "calendar_dates.txt") {
        read_csv(&mut archive, "calendar_dates.txt", |row| {
            let id = row.required("service_id");
            let index = match service_by_id.get(id.as_ref()) {
                Some(&index) => index,
                None => {
                    let index = services.len() as u32;
                    services.push(Service::empty());
                    service_by_id.insert(id.into_owned(), index);
                    index
                }
            };
            let date = parse_date(&row.required("date"))?;
            let service = &mut services[index as usize];
            if row.get("exception_type").as_deref() == Some("1") {
                service.included.push(date);
            } else {
                service.excluded.push(date);
            }
            Ok(())
        })?;
    }

    let shapes = import_shapes(&mut archive, options)?;
    let shape_by_id: HashMap<Arc<str>, u32> =
        shapes.iter().enumerate().map(|(index, shape)| (shape.id.clone(), index as u32)).collect();

    let (mut stops, stations) = import_stops(&mut archive, options, &mut text)?;

    let agency_zones: HashSet<&str> = agencies.iter().map(|agency| &*agency.time_zone).collect();
    if agency_zones.len() == 1 {
        let zone = *agency_zones.iter().next().unwrap();
        for stop in stops.values_mut() {
            if stop.time_zone.as_deref() == Some(zone) {
                stop.time_zone = None;
            }
        }
    }

    let mut routes: Vec<Route> = Vec::new();
    let mut route_by_id: HashMap<Arc<str>, u32> = HashMap::new();
    read_csv(&mut archive, "routes.txt", |row| {
        let raw_id = row.required("route_id");
        let agency_id = row.get("agency_id");
        let agency = if agency_id.as_deref().is_some_and(|id| !id.trim().is_empty()) {
            agency_by_id.get(&agency_id.as_deref().map(str::to_owned)).copied()
        } else if agencies.is_empty() {
            None
        } else {
            Some(0)
        };
        let Some(agency) = agency else {
            bail!("Unknown agency with id '{}' for route '{raw_id}'.", agency_id.unwrap_or_default());
        };
        let color = row.get("route_color").map(|color| color.to_uppercase()).filter(|color| !color.is_empty());
        let text_color =
            row.get("route_text_color").map(|color| color.to_uppercase()).filter(|color| !color.is_empty());
        let id: Arc<str> = Arc::from(mapped(&options.map_route_id, &raw_id));
        let route = Route {
            id: id.clone(),
            agency,
            name: text.intern(&row.required("route_short_name")),
            route_type: RouteType::parse(&row.required("route_type")),
            color: color.unwrap_or_else(|| "000000".to_owned()).into_boxed_str(),
            text_color: text_color.unwrap_or_else(|| "FFFFFF".to_owned()).into_boxed_str(),
        };
        match route_by_id.get(&id) {
            Some(&index) => routes[index as usize] = route,
            None => {
                route_by_id.insert(id, routes.len() as u32);
                routes.push(route);
            }
        }
        Ok(())
    })?;

    let stop_list: Vec<Stop> = stops.into_values().collect();
    let stop_by_id: HashMap<Arc<str>, u32> =
        stop_list.iter().enumerate().map(|(index, stop)| (stop.id.clone(), index as u32)).collect();

    let (trips, trip_by_id, mut store) = import_trips(
        &mut archive,
        options,
        service_window,
        &mut agencies,
        &routes,
        &route_by_id,
        &mut services,
        &mut service_by_id,
        &shapes,
        &shape_by_id,
        &stop_list,
        &stop_by_id,
        &mut text,
    )?;
    let _ = &mut store;

    let fares = fares::import_fares(&mut archive, options, &service_by_id, &agency_by_id).unwrap_or_else(|error| {
        log::provider().warn("Failed to import fares", Some(&error));
        None
    });

    let mut trip_valid = vec![false; trips.len()];
    for &trip in trip_by_id.values() {
        trip_valid[trip as usize] = true;
    }

    let stations: Vec<Station> = stations
        .into_values()
        .map(|record| Station {
            id: record.id,
            name: record.name,
            code: record.code,
            platforms: record.platform_ids.iter().filter_map(|id| stop_by_id.get(id.as_ref()).copied()).collect(),
        })
        .collect();

    let served = store.served_stops(stop_list.len());
    let grouped = group_stop_areas::group_stop_areas(&stop_list, &served, &stations);
    let stop_index = build_stop_index(&store, trip_by_id.values().copied(), &grouped.area_of_stop);
    let mut stop_areas = grouped.stop_areas;
    stop_areas.retain(|id, _| stop_index.area_slots.contains_key(id));
    let area_of_stop: Vec<Option<u32>> = grouped
        .area_of_stop
        .iter()
        .map(|area| area.as_ref().and_then(|id| stop_areas.get_index_of(id)).map(|index| index as u32))
        .collect();

    let mut gtfs = StaticGtfs {
        agencies,
        routes,
        route_by_id,
        stops: stop_list,
        stop_by_id,
        stop_areas,
        stop_index,
        services,
        trips,
        trip_by_id,
        trip_valid,
        shapes,
        shape_index: shape_by_id,
        area_of_stop,
        store,
        fares,
        block_trips: HashMap::new(),
        service_window: Some(service_window),
        trip_ref_index: std::sync::OnceLock::new(),
        route_trips: std::sync::OnceLock::new(),
        realtime_stops: boxcar::Vec::new(),
        realtime_stop_index: std::sync::Mutex::new(HashMap::new()),
    };
    if let Some(post_load) = &options.post_load {
        post_load(&mut gtfs);
    }
    gtfs.index_blocks();
    Ok(gtfs)
}

fn import_shapes(archive: &mut ZipArchive<File>, options: &ImportOptions) -> Result<Vec<Arc<Shape>>> {
    struct RawShape {
        lats: Vec<f64>,
        lons: Vec<f64>,
        seqs: Vec<f64>,
        dists: Vec<Option<f64>>,
    }
    if !has_file(archive, "shapes.txt") {
        return Ok(Vec::new());
    }
    let mut raw: IndexMap<String, RawShape> = IndexMap::new();
    read_csv(archive, "shapes.txt", |row| {
        let id = row.required("shape_id");
        if !raw.contains_key(id.as_ref()) {
            raw.insert(
                id.to_string(),
                RawShape { lats: Vec::new(), lons: Vec::new(), seqs: Vec::new(), dists: Vec::new() },
            );
        }
        let data = raw.get_mut(id.as_ref()).unwrap();
        data.lats.push(js_number(&row.required("shape_pt_lat")));
        data.lons.push(js_number(&row.required("shape_pt_lon")));
        data.seqs.push(js_number(&row.required("shape_pt_sequence")));
        data.dists.push(row.non_empty("shape_dist_traveled").map(|value| js_number(&value)));
        Ok(())
    })?;

    let mut shapes = Vec::with_capacity(raw.len());
    for (id, mut data) in raw {
        let mut indices: Vec<usize> = (0..data.seqs.len()).collect();
        indices.sort_by(|&a, &b| data.seqs[a].partial_cmp(&data.seqs[b]).unwrap_or(std::cmp::Ordering::Equal));
        let compute = options.always_compute_shape_dist_traveled
            || data.dists.iter().any(|dist| dist.is_none_or(|dist| dist.is_nan()));
        let mut points = Vec::with_capacity(indices.len() * 3);
        let mut current = 0.0;
        for (i, &idx) in indices.iter().enumerate() {
            let lat = data.lats[idx];
            let lon = data.lons[idx];
            if compute {
                if i > 0 {
                    let previous = indices[i - 1];
                    current += distance(data.lats[previous], data.lons[previous], lat, lon);
                }
                data.dists[idx] = Some(current);
            }
            points.push(lat);
            points.push(lon);
            points.push(data.dists[idx].unwrap_or(f64::NAN));
        }
        shapes.push(Arc::new(Shape::new(Arc::from(id), points, compute)));
    }
    Ok(shapes)
}

struct StationRecord {
    id: Arc<str>,
    name: Arc<str>,
    code: Option<Box<str>>,
    platform_ids: Vec<Arc<str>>,
}

fn import_stops(
    archive: &mut ZipArchive<File>,
    options: &ImportOptions,
    text: &mut Interner,
) -> Result<(IndexMap<Arc<str>, Stop>, IndexMap<Arc<str>, StationRecord>)> {
    let mut stops: IndexMap<Arc<str>, Stop> = IndexMap::new();
    let mut stations: IndexMap<Arc<str>, StationRecord> = IndexMap::new();
    let mut station_zones: HashMap<String, Arc<str>> = HashMap::new();
    let mut station_wheelchair: HashMap<String, bool> = HashMap::new();
    let mut pending: Vec<(Arc<str>, String)> = Vec::new();
    let mut platforms_by_station: IndexMap<String, Vec<Arc<str>>> = IndexMap::new();

    read_csv(archive, "stops.txt", |row| {
        let raw_id = row.required("stop_id");
        let zone = row.non_empty("stop_timezone").map(|zone| text.intern(&zone));
        if let Some(zone) = &zone {
            station_zones.insert(raw_id.to_string(), zone.clone());
        }
        let location_type = row.get("location_type");
        let wheelchair = parse_availability(row.get("wheelchair_boarding").as_deref());
        let code = row.non_empty("stop_code").map(|code| code.into_owned().into_boxed_str());
        if location_type.as_deref() == Some("1") {
            if let Some(wheelchair) = wheelchair {
                station_wheelchair.insert(raw_id.to_string(), wheelchair);
            }
            let id: Arc<str> = Arc::from(raw_id.as_ref());
            stations.insert(
                id.clone(),
                StationRecord {
                    id,
                    name: text.intern(&row.required("stop_name")),
                    code: code.clone(),
                    platform_ids: Vec::new(),
                },
            );
        }
        let is_platform = matches!(location_type.as_deref(), None | Some("") | Some("0"));
        if !options.import_all_stops && !is_platform {
            return Ok(());
        }

        let parent = row.non_empty("parent_station");
        let id: Arc<str> = Arc::from(mapped(&options.map_stop_id, &raw_id));
        let stop = Stop {
            id: id.clone(),
            name: text.intern(&row.required("stop_name")),
            latitude: js_number(&row.required("stop_lat")),
            longitude: js_number(&row.required("stop_lon")),
            platform_code: row.non_empty("platform_code").map(|code| text.intern(&code)),
            time_zone: zone.clone(),
            parent_station_id: parent.as_deref().map(|parent| text.intern(parent)),
            wheelchair_boarding: wheelchair,
            code,
        };
        if let Some(parent) = &parent {
            if zone.is_none() || wheelchair.is_none() {
                pending.push((id.clone(), parent.to_string()));
            }
            if is_platform {
                platforms_by_station.entry(parent.to_string()).or_default().push(id.clone());
            }
        }
        stops.insert(id, stop);
        Ok(())
    })?;

    for (stop_id, parent) in pending {
        if let Some(stop) = stops.get_mut(&stop_id) {
            if stop.time_zone.is_none() {
                stop.time_zone = station_zones.get(&parent).cloned();
            }
            if stop.wheelchair_boarding.is_none() {
                stop.wheelchair_boarding = station_wheelchair.get(&parent).copied();
            }
        }
    }
    for (station_id, platforms) in platforms_by_station {
        if let Some(station) = stations.get_mut(station_id.as_str()) {
            station.platform_ids = platforms;
        }
    }
    Ok((stops, stations))
}

#[allow(clippy::too_many_arguments)]
fn import_trips(
    archive: &mut ZipArchive<File>,
    options: &ImportOptions,
    service_window: (Day, Day),
    agencies: &mut [Agency],
    routes: &[Route],
    route_by_id: &HashMap<Arc<str>, u32>,
    services: &mut Vec<Service>,
    service_by_id: &mut HashMap<String, u32>,
    shapes: &[Arc<Shape>],
    shape_by_id: &HashMap<Arc<str>, u32>,
    stop_list: &[Stop],
    stop_by_id: &HashMap<Arc<str>, u32>,
    text: &mut Interner,
) -> Result<(Vec<Trip>, IndexMap<Arc<str>, u32>, StopTimeStore)> {
    let mut trips: Vec<Trip> = Vec::new();
    let mut trip_by_id: IndexMap<Arc<str>, u32> = IndexMap::new();
    let mut excluded: HashSet<String> = HashSet::new();
    let mut window_cache: HashMap<u32, bool> = HashMap::new();

    read_csv(archive, "trips.txt", |row| {
        let raw_trip_id = row.required("trip_id");
        let trip_id = mapped(&options.map_trip_id, &raw_trip_id);
        let route_id = mapped(&options.map_route_id, &row.required("route_id"));
        if trip_by_id.contains_key(trip_id.as_str()) || excluded.contains(&trip_id) {
            return Ok(());
        }
        let Some(&route) = route_by_id.get(route_id.as_str()) else {
            bail!("Unknown route with id '{route_id}' for trip '{trip_id}'.");
        };
        let service_id = row.required("service_id");
        let service = match service_by_id.get(service_id.as_ref()) {
            Some(&index) => index,
            None => {
                let index = services.len() as u32;
                services.push(Service::empty());
                service_by_id.insert(service_id.into_owned(), index);
                index
            }
        };
        let direction = js_number(row.get("direction_id").as_deref().unwrap_or("0"));
        let mut trip = Trip {
            id: Arc::from(trip_id.as_str()),
            route,
            service,
            direction: if direction.fract() == 0.0 && (0.0..255.0).contains(&direction) {
                direction as u8
            } else {
                u8::MAX
            },
            headsign: row.non_empty("trip_headsign").map(|headsign| text.intern(&headsign)),
            block: row.non_empty("block_id").filter(|_| !options.ignore_blocks).map(|block| text.intern(&block)),
            shape: row.get("shape_id").and_then(|shape| shape_by_id.get(shape.as_ref()).copied()),
            wheelchair_accessible: parse_availability(row.get("wheelchair_accessible").as_deref()),
            bikes_allowed: parse_availability(row.get("bikes_allowed").as_deref()),
            short_name: row.non_empty("trip_short_name").map(|name| text.intern(&name)),
        };
        let accepted = options.filter_trips.as_ref().is_none_or(|filter| {
            let route = &routes[route as usize];
            let agency = &mut agencies[route.agency as usize];
            filter(&mut TripFilterView { trip: &mut trip, route, agency_id: &mut agency.id })
        });
        let in_window = *window_cache.entry(service).or_insert_with(|| {
            let service = &services[service as usize];
            let mut date = service_window.0;
            while date <= service_window.1 {
                if service.runs_on(date) {
                    return true;
                }
                date = date.add(1);
            }
            false
        });
        if accepted && in_window {
            trip_by_id.insert(trip.id.clone(), trips.len() as u32);
            trips.push(trip);
        } else {
            excluded.insert(trip_id);
        }
        Ok(())
    })?;

    let total_trips = trips.len();
    let mut trip_count = vec![0u32; total_trips];
    let mut total_rows = 0usize;
    read_csv(archive, "stop_times.txt", |row| {
        if row.required("stop_id").is_empty() {
            return Ok(());
        }
        let trip_id = mapped(&options.map_trip_id, &row.required("trip_id"));
        if let Some(&trip) = trip_by_id.get(trip_id.as_str()) {
            trip_count[trip as usize] += 1;
            total_rows += 1;
        }
        Ok(())
    })?;

    let mut trip_start = vec![0u32; total_trips];
    let mut cursor = 0u32;
    for trip in 0..total_trips {
        trip_start[trip] = cursor;
        cursor += trip_count[trip];
    }

    let mut headsign_list: Vec<Arc<str>> = vec![Arc::from("")];
    let mut headsign_index: HashMap<Arc<str>, u32> = HashMap::new();
    let mut stop_idx = vec![0u32; total_rows];
    let mut sequence = vec![0u32; total_rows];
    let mut flags = vec![0u8; total_rows];
    let mut arrival_secs = vec![0u32; total_rows];
    let mut departure_secs = vec![0u32; total_rows];
    let mut distance_traveled = vec![0f32; total_rows];
    let mut headsign_idx: Option<Vec<u32>> = None;
    let mut write_cursor = vec![0u32; total_trips];

    read_csv(archive, "stop_times.txt", |row| {
        if row.required("stop_id").is_empty() {
            return Ok(());
        }
        let trip_id = mapped(&options.map_trip_id, &row.required("trip_id"));
        let Some(&trip) = trip_by_id.get(trip_id.as_str()) else {
            if excluded.contains(&trip_id) {
                return Ok(());
            }
            bail!("Unknown trip with id '{trip_id}' in stop_times.txt.");
        };
        let stop_id = mapped(&options.map_stop_id, &row.required("stop_id"));
        let Some(&stop) = stop_by_id.get(stop_id.as_str()) else {
            bail!("Unknown stop with id '{stop_id}' in stop_times.txt.");
        };
        let idx = (trip_start[trip as usize] + write_cursor[trip as usize]) as usize;
        write_cursor[trip as usize] += 1;

        let arrival = row.required("arrival_time");
        let departure = row.required("departure_time");
        let a_secs = parse_gtfs_time(&mapped(&options.map_time, &arrival));
        let d_secs =
            if arrival == departure { a_secs } else { parse_gtfs_time(&mapped(&options.map_time, &departure)) };

        stop_idx[idx] = stop;
        if let Some(headsign) = row.non_empty("stop_headsign") {
            let headsign = text.intern(&headsign);
            let index = match headsign_index.get(&headsign) {
                Some(&index) => index,
                None => {
                    let index = headsign_list.len() as u32;
                    headsign_list.push(headsign.clone());
                    headsign_index.insert(headsign, index);
                    index
                }
            };
            headsign_idx.get_or_insert_with(|| vec![0u32; total_rows])[idx] = index;
        }
        sequence[idx] = to_uint32(js_number(&row.required("stop_sequence")));
        let pickup = match row.get("pickup_type").as_deref() {
            Some("1") => NO_PICKUP,
            Some("2") => PHONE_PICKUP,
            Some("3") => DRIVER_PICKUP,
            _ => 0,
        };
        let drop_off = if row.get("drop_off_type").as_deref() == Some("1") { NO_DROP_OFF } else { 0 };
        flags[idx] = pickup | drop_off;
        arrival_secs[idx] = to_uint32(a_secs);
        departure_secs[idx] = to_uint32(d_secs);
        distance_traveled[idx] = match row.non_empty("shape_dist_traveled") {
            Some(value) => js_number(&value) as f32,
            None => f32::NAN,
        };
        Ok(())
    })?;

    let mut order: Vec<usize> = Vec::new();
    for trip in 0..total_trips {
        let start = trip_start[trip] as usize;
        let count = trip_count[trip] as usize;
        if count <= 1 {
            continue;
        }
        if (1..count).all(|i| sequence[start + i] >= sequence[start + i - 1]) {
            continue;
        }
        order.clear();
        order.extend(start..start + count);
        order.sort_by_key(|&index| sequence[index]);
        let permute_u32 = |column: &mut [u32]| {
            let values: Vec<u32> = order.iter().map(|&index| column[index]).collect();
            column[start..start + count].copy_from_slice(&values);
        };
        permute_u32(&mut stop_idx);
        if let Some(headsigns) = &mut headsign_idx {
            permute_u32(headsigns);
        }
        permute_u32(&mut sequence);
        permute_u32(&mut arrival_secs);
        permute_u32(&mut departure_secs);
        let flag_values: Vec<u8> = order.iter().map(|&index| flags[index]).collect();
        flags[start..start + count].copy_from_slice(&flag_values);
        let distance_values: Vec<f32> = order.iter().map(|&index| distance_traveled[index]).collect();
        distance_traveled[start..start + count].copy_from_slice(&distance_values);
    }

    let mut projected: HashMap<(u32, u32), f32> = HashMap::new();
    for trip in 0..total_trips {
        let start = trip_start[trip] as usize;
        let count = trip_count[trip] as usize;
        if count == 0 {
            continue;
        }
        let shape = trips[trip].shape;
        let recalculated = shape.is_some_and(|shape| shapes[shape as usize].recalculated_distances);
        let recompute_all = options.always_compute_shape_dist_traveled || recalculated;
        let needs = recompute_all || distance_traveled[start..start + count].iter().any(|d| d.is_nan());
        if !needs {
            continue;
        }
        match shape {
            None => {
                let mut current = 0.0f64;
                for i in 0..count {
                    let idx = start + i;
                    if i > 0 {
                        let previous = &stop_list[stop_idx[idx - 1] as usize];
                        let stop = &stop_list[stop_idx[idx] as usize];
                        current += distance(previous.latitude, previous.longitude, stop.latitude, stop.longitude);
                    }
                    distance_traveled[idx] = current as f32;
                }
            }
            Some(shape) => {
                for i in 0..count {
                    let idx = start + i;
                    if recompute_all || distance_traveled[idx].is_nan() {
                        let stop = stop_idx[idx];
                        distance_traveled[idx] = *projected.entry((shape, stop)).or_insert_with(|| {
                            let stop = &stop_list[stop as usize];
                            shapes[shape as usize].find_closest_point_distance(stop.latitude, stop.longitude) as f32
                        });
                    }
                }
            }
        }
    }
    drop(projected);

    let mut trip_first_arrival_secs = vec![0u32; total_trips];
    let mut trip_last_arrival_secs = vec![0u32; total_trips];
    let mut trip_last_departure_secs = vec![0u32; total_trips];
    trip_by_id.retain(|_, trip| trip_count[*trip as usize] >= 2);
    for &trip in trip_by_id.values() {
        let start = trip_start[trip as usize] as usize;
        let last = start + trip_count[trip as usize] as usize - 1;
        trip_first_arrival_secs[trip as usize] = arrival_secs[start];
        trip_last_arrival_secs[trip as usize] = arrival_secs[last];
        trip_last_departure_secs[trip as usize] = departure_secs[last];
    }

    let mut store = StopTimeStore {
        arrival_secs,
        departure_secs,
        trip_start,
        trip_count,
        trip_first_arrival_secs,
        trip_last_arrival_secs,
        trip_last_departure_secs,
        headsign_list,
        ..Default::default()
    };
    store.set_stop_time_columns(StopTimeColumns {
        stop_idx,
        sequence,
        flags,
        distance: distance_traveled,
        headsign_idx,
    });
    Ok((trips, trip_by_id, store))
}
