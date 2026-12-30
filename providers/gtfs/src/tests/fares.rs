use std::sync::Arc;

use super::support::*;
use crate::config::ImportOptions;
use crate::departures::compute_journey_calls;
use crate::static_gtfs::fares::{FareMediaType, JourneyFares};

const LEG_RULES: &str = "network_id,from_area_id,to_area_id,from_timeframe_group_id,fare_product_id,rule_priority";
const RIDERS: &str = "rider_category_id,rider_category_name,is_default_fare_category\nadult,Adult,1\nyouth,Youth,0\n";
const MEDIA: &str = "fare_media_id,fare_media_name,fare_media_type\ncard,Card,2\nbank,,3\n";
const AREAS: &str = "area_id,area_name\neast,East\nwest,West\n";
const STOP_AREAS: &str = "area_id,stop_id\nwest,A\nwest,B\neast,C\n";
const PRODUCTS: &str = "fare_product_id,fare_product_name,rider_category_id,fare_media_id,amount,currency\n\
    short,Short trip,adult,card,1.50,EUR\nshort,Short trip,adult,bank,1.50,EUR\nshort,Short trip,youth,card,0.50,EUR\n\
    long,Long trip,adult,card,1.80,EUR\nlong,Long trip,adult,bank,2.00,EUR\nlong,Long trip,youth,,0,EUR\n\
    free,Free,adult,card,0,EUR\n";

fn fares_with(leg_rules: &str, files: &[(&'static str, &str)], times: [&str; 3]) -> Option<JourneyFares> {
    let stop_times = format!(
        "trip_id,arrival_time,departure_time,stop_id,stop_sequence,shape_dist_traveled\noriginal,{0},{0},A,1,0\noriginal,{1},{1},B,2,1000\noriginal,{2},{2},C,3,2000\n",
        times[0], times[1], times[2]
    );
    let mut archive = base_files(
        "route_id,service_id,trip_id,direction_id,shape_id\nline:1,service,original,0,shape:original\n",
        &stop_times,
        SHAPES,
        "Europe/Paris",
        "stop_id,stop_name,stop_lat,stop_lon\nA,A,0,0\nB,B,0,0.01\nC,C,0,0.02\n",
    );
    let defaults = [
        ("fare_products.txt", PRODUCTS),
        ("rider_categories.txt", RIDERS),
        ("fare_media.txt", MEDIA),
        ("areas.txt", AREAS),
        ("stop_areas.txt", STOP_AREAS),
        ("route_networks.txt", "network_id,route_id\ncity,line:1\n"),
    ];
    archive.push(("fare_leg_rules.txt", leg_rules.to_owned()));
    for (name, content) in defaults {
        if !files.iter().any(|(overridden, _)| *overridden == name) {
            archive.push((name, content.to_owned()));
        }
    }
    archive.extend(files.iter().map(|(name, content)| (*name, (*content).to_owned())));
    let source = Arc::new(source_with(options(|_| {}), import(archive, &ImportOptions::default()), &[]));
    compute_journey_calls(&[source], "network:ServiceJourney:original", "2026-05-18", true).unwrap().unwrap().fares
}

const MORNING: [&str; 3] = ["08:00:00", "08:10:00", "08:20:00"];

fn prices(fares: &JourneyFares) -> Vec<(Option<&str>, Option<&str>, f64)> {
    fares.fares.iter().map(|fare| (fare.from.as_deref(), fare.to.as_deref(), fare.ticket.amount)).collect()
}

#[test]
fn prices_each_pair_of_zones() {
    let rules = format!("{LEG_RULES}\ncity,,,,long,1\ncity,west,west,,short,1\n");
    let fares = fares_with(&rules, &[], MORNING).unwrap();

    assert_eq!(prices(&fares), [(Some("west"), Some("west"), 1.5), (Some("west"), Some("east"), 2.0)]);
    let zones: Vec<_> = fares.calls.iter().map(|call| (call.stop_order, call.zone_ids.join(","))).collect();
    assert_eq!(zones, [(1, "west".to_owned()), (2, "west".to_owned()), (3, "east".to_owned())]);
}

#[test]
fn prefers_the_bank_card_and_keeps_the_other_media() {
    let rules = format!("{LEG_RULES}\ncity,,,,long,1\n");
    let fares = fares_with(&rules, &[], MORNING).unwrap();

    let ticket = &fares.fares[0].ticket;
    assert_eq!((ticket.name.as_str(), ticket.amount), ("Long trip", 2.0));
    let media: Vec<_> = ticket.media.iter().map(|media| (media.kind, media.amount)).collect();
    assert_eq!(media, [(FareMediaType::TransitCard, 1.8), (FareMediaType::BankCard, 2.0)]);
}

#[test]
fn drops_the_zones_when_they_do_not_change_the_price() {
    let rules = format!("{LEG_RULES}\ncity,,,,short,1\n");
    let fares = fares_with(&rules, &[], MORNING).unwrap();

    assert_eq!(prices(&fares), [(None, None, 1.5)]);
    assert!(fares.zones.is_empty() && fares.calls.is_empty());
}

#[test]
fn takes_the_cheapest_zone_of_a_shared_stop() {
    let rules = format!("{LEG_RULES}\ncity,,,,long,1\ncity,west,west,,short,1\n");
    let areas = "area_id,stop_id\nwest,A\nwest,B\neast,C\nwest,C\n";
    let fares = fares_with(&rules, &[("stop_areas.txt", areas)], MORNING).unwrap();

    assert_eq!(prices(&fares), [(Some("west"), Some("west"), 1.5)]);
    assert_eq!(fares.calls[2].zone_ids, ["west"]);
}

#[test]
fn follows_the_civil_day_past_midnight() {
    let rules = format!("{LEG_RULES}\ncity,,,monday,long,1\ncity,,,tuesday,free,1\n");
    let dates = "service_id,date,exception_type\nmon,20260518,1\ntue,20260519,1\n";
    let timeframes = "timeframe_group_id,start_time,end_time,service_id\nmonday,,,mon\ntuesday,,,tue\n";
    let extra = [("timeframes.txt", timeframes), ("calendar_dates.txt", dates)];

    assert_eq!(prices(&fares_with(&rules, &extra, MORNING).unwrap()), [(None, None, 2.0)]);
    let night = ["24:10:00", "24:20:00", "24:30:00"];
    assert_eq!(prices(&fares_with(&rules, &extra, night).unwrap()), [(None, None, 0.0)]);
}

#[test]
fn applies_only_the_rules_of_highest_priority() {
    let rules = format!("{LEG_RULES}\ncity,,,,short,0\ncity,,east,,long,1\n");
    let fares = fares_with(&rules, &[], MORNING).unwrap();

    assert_eq!(prices(&fares), [(Some("west"), Some("west"), 1.5), (Some("west"), Some("east"), 2.0)]);
}

#[test]
fn reserves_blank_zones_for_unlisted_ones_without_priorities() {
    let rules = "network_id,from_area_id,to_area_id,fare_product_id\n,west,west,short\n,,,long\n";
    let fares = fares_with(rules, &[], MORNING).unwrap();

    assert_eq!(prices(&fares), [(Some("west"), Some("west"), 1.5)]);
}

#[test]
fn tells_nothing_of_a_line_without_rules() {
    let rules = format!("{LEG_RULES}\nregion,,,,long,1\n");
    assert_eq!(fares_with(&rules, &[], MORNING), None);
}

#[test]
fn applies_a_lone_network_no_line_is_attached_to() {
    let routes = [("route_networks.txt", "network_id,route_id\n")];
    let lone = format!("{LEG_RULES}\ncity,,,,short,1\n");
    assert_eq!(prices(&fares_with(&lone, &routes, MORNING).unwrap()), [(None, None, 1.5)]);

    let several = format!("{LEG_RULES}\ncity,,,,short,1\nregion,,,,long,1\n");
    assert_eq!(fares_with(&several, &routes, MORNING), None);
}

#[test]
fn tells_whether_the_way_back_costs_the_same() {
    let both_ways = |rules: &str| -> Vec<bool> {
        let fares = fares_with(&format!("{LEG_RULES}\n{rules}"), &[], MORNING).unwrap();
        fares.fares.iter().map(|fare| fare.both_ways).collect()
    };
    assert_eq!(both_ways("city,west,west,,short,1\ncity,west,east,,long,1\ncity,east,west,,long,1\n"), [true, true]);
    assert_eq!(both_ways("city,west,west,,short,1\ncity,west,east,,long,1\ncity,east,west,,short,1\n"), [true, false]);
}

#[test]
fn merges_the_two_ways_of_a_round_trip() {
    let rules = format!("{LEG_RULES}\ncity,,,,long,1\ncity,west,west,,short,1\n");
    let areas = "area_id,stop_id\nwest,A\neast,B\nwest,C\n";
    let fares = fares_with(&rules, &[("stop_areas.txt", areas)], MORNING).unwrap();

    assert_eq!(prices(&fares), [(Some("west"), Some("east"), 2.0), (Some("west"), Some("west"), 1.5)]);
}

const ATTRIBUTES: &str = "fare_id,price,currency_type,payment_method,transfers,agency_id,transfer_duration\n\
    short,1.50,EUR,1,,agency,900\nlong,2.00,EUR,0,,agency,3600\n";

fn attributes_with(attributes: &str, rules: Option<&str>, options: ImportOptions) -> Option<JourneyFares> {
    let mut archive = base_files(
        "route_id,service_id,trip_id,direction_id,shape_id\nline:1,service,original,0,shape:original\n",
        "trip_id,arrival_time,departure_time,stop_id,stop_sequence,shape_dist_traveled\noriginal,08:00:00,08:00:00,A,1,0\noriginal,08:10:00,08:10:00,B,2,1000\noriginal,08:20:00,08:20:00,C,3,2000\n",
        SHAPES,
        "Europe/Paris",
        "stop_id,stop_name,stop_lat,stop_lon,zone_id\nA,A,0,0,west\nB,B,0,0.01,\"west,east\"\nC,C,0,0.02,east\n",
    );
    archive.push(("fare_attributes.txt", attributes.to_owned()));
    if let Some(rules) = rules {
        archive.push(("fare_rules.txt", rules.to_owned()));
    }
    let source = Arc::new(source_with(super::support::options(|_| {}), import(archive, &options), &[]));
    compute_journey_calls(&[source], "network:ServiceJourney:original", "2026-05-18", true).unwrap().unwrap().fares
}

#[test]
fn prefers_an_attribute_that_covers_the_whole_ride() {
    let fares = attributes_with(ATTRIBUTES, None, ImportOptions::default()).unwrap();
    assert_eq!(prices(&fares), [(None, None, 1.5)]);

    let expired = ATTRIBUTES.replace("EUR,0,,agency,3600", "EUR,0,,agency,60").replace(",900", ",1");
    assert_eq!(prices(&attributes_with(&expired, None, ImportOptions::default()).unwrap()), [(None, None, 1.5)]);
}

#[test]
fn limits_an_attribute_to_its_lines() {
    let rules = "fare_id,route_id\nshort,line:2\nlong,line:1\n";
    let fares = attributes_with(ATTRIBUTES, Some(rules), ImportOptions::default()).unwrap();
    assert_eq!(prices(&fares), [(None, None, 2.0)]);

    let elsewhere = "fare_id,route_id\nshort,line:2\nlong,line:2\n";
    assert_eq!(attributes_with(ATTRIBUTES, Some(elsewhere), ImportOptions::default()), None);
}

#[test]
fn matches_the_zones_an_attribute_contains() {
    let attributes = ATTRIBUTES.replace(",900", ",");
    let rules = "fare_id,route_id,contains_id\nshort,,west\nlong,,west\nlong,,east\n";
    let fares = attributes_with(&attributes, Some(rules), ImportOptions::default()).unwrap();
    assert_eq!(prices(&fares), [(Some("west"), Some("west"), 1.5), (Some("west"), Some("east"), 2.0)]);
}

#[test]
fn renames_or_drops_an_attribute() {
    let map_fare = |id: &str| (id != "short").then(|| "Single".to_owned());
    let options = ImportOptions { map_fare: Some(Box::new(map_fare)), ..Default::default() };
    let fares = attributes_with(ATTRIBUTES, None, options).unwrap();
    assert_eq!((fares.fares[0].ticket.name.as_str(), fares.fares[0].ticket.amount), ("Single", 2.0));
}

#[test]
fn falls_back_on_attributes_when_no_line_is_attached_to_the_networks() {
    let several = format!("{LEG_RULES}\ncity,,,,short,1\nregion,,,,long,1\n");
    let files = [
        ("route_networks.txt", "network_id,route_id\n"),
        ("fare_attributes.txt", "fare_id,price,currency_type,transfer_duration\ncard,1.30,EUR,\n"),
    ];
    assert_eq!(prices(&fares_with(&several, &files, MORNING).unwrap()), [(None, None, 1.3)]);
}

#[test]
fn prefers_the_attribute_dedicated_to_the_line() {
    let rules = "fare_id,route_id,contains_id\nshort,,west\nshort,,east\nlong,line:1,\n";
    let fares = attributes_with(ATTRIBUTES, Some(rules), ImportOptions::default()).unwrap();
    assert_eq!(prices(&fares), [(None, None, 2.0)]);
}

#[test]
fn tells_nothing_when_part_of_the_journey_has_no_price() {
    let rules = "fare_id,route_id,contains_id\nshort,,west\nlong,line:2,\n";
    assert_eq!(attributes_with(ATTRIBUTES, Some(rules), ImportOptions::default()), None);
}
