use std::collections::{HashMap, HashSet};
use std::fs::File;

use anyhow::Result;
use zip::ZipArchive;

use super::csv_reader::{Row, has_file, read_csv};
use super::mapped;
use crate::config::ImportOptions;
use crate::static_gtfs::fares::{FareLegRule, FareMedia, FareMediaType, FareProduct, FareZone, Fares, Timeframe};
use crate::util::time::parse_gtfs_time;

const FULL_DAY_SECS: i64 = 86_400;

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
) -> Result<Option<Fares>> {
    if !has_file(archive, "fare_leg_rules.txt") || !has_file(archive, "fare_products.txt") {
        return Ok(None);
    }
    let mut fares = Fares::default();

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
        fares.products.entry(row.required("fare_product_id").into_owned()).or_default().push(FareProduct {
            name: row.required("fare_product_name").into_owned(),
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
    if fares.network_of_route.is_empty() && networks.len() == 1 {
        for rule in &mut fares.rules {
            rule.network = None;
        }
    }

    Ok(Some(fares))
}
