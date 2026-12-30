use std::collections::{BTreeSet, HashMap, HashSet};
use std::fs::File;

use anyhow::Result;
use zip::ZipArchive;

use super::csv_reader::{Row, has_file, read_csv};
use super::mapped;
use crate::config::ImportOptions;
use crate::static_gtfs::fares::attributes::{FareAttribute, FareAttributes, FareRule};
use crate::static_gtfs::fares::leg_rules::{FareLegRule, FareLegRules, FareMedia, FareProduct, Timeframe};
use crate::static_gtfs::fares::{FareMediaType, FareZone, Fares, Ticket};
use crate::util::time::parse_gtfs_time;

const FULL_DAY_SECS: i64 = 86_400;
const DEFAULT_TICKET_NAME: &str = "Ticket";

fn read_optional(
    archive: &mut ZipArchive<File>,
    file_name: &str,
    on_record: impl FnMut(&Row) -> Result<()>,
) -> Result<()> {
    if has_file(archive, file_name) { read_csv(archive, file_name, on_record) } else { Ok(()) }
}

pub fn import_fares(
    archive: &mut ZipArchive<File>,
    options: &ImportOptions,
    service_by_id: &HashMap<String, u32>,
    agency_by_id: &HashMap<Option<String>, u32>,
) -> Result<Option<Fares>> {
    if let Some(fares) = import_leg_rules(archive, options, service_by_id)? {
        return Ok(Some(Fares::LegRules(fares)));
    }
    Ok(import_attributes(archive, options, agency_by_id)?.map(Fares::Attributes))
}

fn import_leg_rules(
    archive: &mut ZipArchive<File>,
    options: &ImportOptions,
    service_by_id: &HashMap<String, u32>,
) -> Result<Option<FareLegRules>> {
    if !has_file(archive, "fare_leg_rules.txt") || !has_file(archive, "fare_products.txt") {
        return Ok(None);
    }
    let mut fares = FareLegRules::default();

    let mut default_categories: HashSet<String> = HashSet::new();
    read_optional(archive, "rider_categories.txt", |row| {
        if row.get("is_default_fare_category").as_deref() == Some("1") {
            default_categories.insert(row.required("rider_category_id").into_owned());
        }
        Ok(())
    })?;

    let mut media_by_id: HashMap<String, FareMedia> = HashMap::new();
    read_optional(archive, "fare_media.txt", |row| {
        let media = FareMedia {
            kind: FareMediaType::parse(&row.required("fare_media_type")),
            name: row.non_empty("fare_media_name").map(|name| name.into_owned()),
        };
        media_by_id.insert(row.required("fare_media_id").into_owned(), media);
        Ok(())
    })?;

    read_csv(archive, "fare_products.txt", |row| {
        if row.non_empty("rider_category_id").is_some_and(|category| !default_categories.contains(category.as_ref())) {
            return Ok(());
        }
        let Ok(amount) = row.required("amount").trim().parse::<f64>() else {
            return Ok(());
        };
        let name = row.required("fare_product_name");
        let Some(name) = options.map_fare.as_ref().map_or_else(|| Some(name.to_string()), |map| map(&name)) else {
            return Ok(());
        };
        fares.products.entry(row.required("fare_product_id").into_owned()).or_default().push(FareProduct {
            name,
            amount,
            currency: row.required("currency").into_owned(),
            media: row.non_empty("fare_media_id").and_then(|id| media_by_id.get(id.as_ref()).cloned()),
        });
        Ok(())
    })?;

    let mut zone_by_id: HashMap<String, u32> = HashMap::new();
    read_optional(archive, "areas.txt", |row| {
        let id = row.required("area_id").into_owned();
        zone_by_id.insert(id.clone(), fares.zones.len() as u32);
        let name = row.non_empty("area_name").map_or_else(|| id.clone(), |name| name.into_owned());
        fares.zones.push(FareZone { id, name });
        Ok(())
    })?;
    read_optional(archive, "stop_areas.txt", |row| {
        let Some(&zone) = zone_by_id.get(row.required("area_id").as_ref()) else {
            return Ok(());
        };
        let raw_id = row.required("stop_id");
        let stop_id = mapped(&options.map_stop_id, &raw_id);
        let mut add = |id: String| {
            let zones = fares.zones_of_stop.entry(id).or_default();
            if !zones.contains(&zone) {
                zones.push(zone);
            }
        };
        if stop_id != raw_id {
            add(raw_id.into_owned());
        }
        add(stop_id);
        Ok(())
    })?;

    read_csv(archive, "routes.txt", |row| {
        if let Some(network) = row.non_empty("network_id") {
            let route_id = mapped(&options.map_route_id, &row.required("route_id"));
            fares.network_of_route.insert(route_id, network.into_owned());
        }
        Ok(())
    })?;
    read_optional(archive, "route_networks.txt", |row| {
        let route_id = mapped(&options.map_route_id, &row.required("route_id"));
        fares.network_of_route.insert(route_id, row.required("network_id").into_owned());
        Ok(())
    })?;

    let mut timeframe_by_id: HashMap<String, u32> = HashMap::new();
    read_optional(archive, "timeframes.txt", |row| {
        let next = fares.timeframes.len() as u32;
        let group = *timeframe_by_id.entry(row.required("timeframe_group_id").into_owned()).or_insert(next);
        if group == next {
            fares.timeframes.push(Vec::new());
        }
        let Some(&service) = service_by_id.get(row.required("service_id").as_ref()) else {
            return Ok(());
        };
        let secs = |name: &str| row.non_empty(name).map(|time| parse_gtfs_time(&time) as i64);
        fares.timeframes[group as usize].push(Timeframe {
            start_secs: secs("start_time").unwrap_or(0),
            end_secs: secs("end_time").unwrap_or(FULL_DAY_SECS),
            service,
        });
        Ok(())
    })?;

    read_csv(archive, "fare_leg_rules.txt", |row| {
        fares.has_priorities |= row.get("rule_priority").is_some();
        let mut is_resolved = true;
        let mut resolve = |name: &str, ids: &HashMap<String, u32>| {
            let id = row.non_empty(name)?;
            let index = ids.get(id.as_ref()).copied();
            is_resolved &= index.is_some();
            index
        };
        let from_zone = resolve("from_area_id", &zone_by_id);
        let to_zone = resolve("to_area_id", &zone_by_id);
        let from_timeframe = resolve("from_timeframe_group_id", &timeframe_by_id);
        let to_timeframe = resolve("to_timeframe_group_id", &timeframe_by_id);
        if is_resolved {
            fares.rules.push(FareLegRule {
                network: row.non_empty("network_id").map(|id| id.into_owned()),
                from_zone,
                to_zone,
                from_timeframe,
                to_timeframe,
                product: row.required("fare_product_id").into_owned(),
                priority: row.required("rule_priority").trim().parse().unwrap_or(0),
            });
        }
        Ok(())
    })?;

    let networks: HashSet<Option<String>> = fares.rules.iter().map(|rule| rule.network.clone()).collect();
    if fares.network_of_route.is_empty() && !networks.contains(&None) {
        if networks.len() != 1 {
            return Ok(None);
        }
        for rule in &mut fares.rules {
            rule.network = None;
        }
    }

    Ok(Some(fares))
}

fn import_attributes(
    archive: &mut ZipArchive<File>,
    options: &ImportOptions,
    agency_by_id: &HashMap<Option<String>, u32>,
) -> Result<Option<FareAttributes>> {
    if !has_file(archive, "fare_attributes.txt") {
        return Ok(None);
    }
    let mut fares = FareAttributes::default();
    let mut fare_by_id: HashMap<String, usize> = HashMap::new();
    read_csv(archive, "fare_attributes.txt", |row| {
        let id = row.required("fare_id");
        let name = options.map_fare.as_ref().map_or_else(|| Some(DEFAULT_TICKET_NAME.to_owned()), |map| map(&id));
        let (Some(name), Ok(amount)) = (name, row.required("price").trim().parse::<f64>()) else {
            return Ok(());
        };
        let agency = match row.non_empty("agency_id") {
            Some(agency) if agency_by_id.len() > 1 => match agency_by_id.get(&Some(agency.into_owned())) {
                Some(&agency) => Some(agency),
                None => return Ok(()),
            },
            _ => None,
        };
        fare_by_id.insert(id.into_owned(), fares.fares.len());
        fares.fares.push(FareAttribute {
            ticket: Ticket { name, amount, currency: row.required("currency_type").into_owned(), media: Vec::new() },
            agency,
            duration_secs: row.non_empty("transfer_duration").and_then(|secs| secs.trim().parse().ok()),
            rules: Vec::new(),
        });
        Ok(())
    })?;

    let mut zone_by_id: HashMap<String, u32> = HashMap::new();
    let mut zone_of = |id: &str, zones: &mut Vec<FareZone>| {
        *zone_by_id.entry(id.to_owned()).or_insert_with(|| {
            zones.push(FareZone { id: id.to_owned(), name: id.to_owned() });
            zones.len() as u32 - 1
        })
    };
    read_optional(archive, "fare_rules.txt", |row| {
        let Some(&fare) = fare_by_id.get(row.required("fare_id").as_ref()) else {
            return Ok(());
        };
        let mut zone = |name: &str| row.non_empty(name).map(|id| zone_of(&id, &mut fares.zones));
        let rule = FareRule {
            route: row.non_empty("route_id").map(|id| mapped(&options.map_route_id, &id)),
            origin: zone("origin_id"),
            destination: zone("destination_id"),
            contains: BTreeSet::from_iter(zone("contains_id")),
        };
        let rules = &mut fares.fares[fare].rules;
        let same = rules.iter_mut().find(|known| {
            known.route == rule.route && known.origin == rule.origin && known.destination == rule.destination
        });
        match same {
            Some(known) => known.contains.extend(rule.contains),
            None => rules.push(rule),
        }
        Ok(())
    })?;
    if !fares.zones.is_empty() {
        read_csv(archive, "stops.txt", |row| {
            if let Some(ids) = row.non_empty("zone_id") {
                let zones = ids.split(',').map(|id| zone_of(id.trim(), &mut fares.zones)).collect();
                fares.zones_of_stop.insert(mapped(&options.map_stop_id, &row.required("stop_id")), zones);
            }
            Ok(())
        })?;
    }

    Ok((!fares.fares.is_empty()).then_some(fares))
}
