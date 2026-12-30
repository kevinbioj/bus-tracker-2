use std::collections::{HashMap, HashSet};

use serde::Serialize;

use crate::journeys::journey::{Call, CallStatus};
use crate::static_gtfs::stop_time_store::{NO_DROP_OFF, NO_PICKUP};
use crate::static_gtfs::{Service, StaticGtfs, Stop, Trip};
use crate::util::date::Day;
use crate::util::time::offset_ms;

const DAY_SECS: i64 = 86_400;

#[derive(Serialize, Clone, Copy, PartialEq, Eq, Debug)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum FareMediaType {
    None,
    Paper,
    TransitCard,
    BankCard,
    App,
}

impl FareMediaType {
    pub fn parse(value: &str) -> FareMediaType {
        match value.trim() {
            "1" => FareMediaType::Paper,
            "2" => FareMediaType::TransitCard,
            "3" => FareMediaType::BankCard,
            "4" => FareMediaType::App,
            _ => FareMediaType::None,
        }
    }
}

#[derive(Clone)]
pub struct FareMedia {
    pub kind: FareMediaType,
    pub name: Option<String>,
}

pub struct FareProduct {
    pub name: String,
    pub amount: f64,
    pub currency: String,
    pub media: Option<FareMedia>,
}

pub struct FareZone {
    pub id: String,
    pub name: String,
}

pub struct Timeframe {
    pub start_secs: i64,
    pub end_secs: i64,
    pub service: u32,
}

pub struct FareLegRule {
    pub network: Option<String>,
    pub from_zone: Option<u32>,
    pub to_zone: Option<u32>,
    pub from_timeframe: Option<u32>,
    pub to_timeframe: Option<u32>,
    pub product: String,
    pub priority: u32,
}

#[derive(Default)]
pub struct Fares {
    pub zones: Vec<FareZone>,
    pub zones_of_stop: HashMap<String, Vec<u32>>,
    pub network_of_route: HashMap<String, String>,
    pub timeframes: Vec<Vec<Timeframe>>,
    pub products: HashMap<String, Vec<FareProduct>>,
    pub rules: Vec<FareLegRule>,
    pub has_priorities: bool,
}

#[derive(Serialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JourneyFareMedia {
    #[serde(rename = "type")]
    pub kind: FareMediaType,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    pub amount: f64,
}

#[derive(Serialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JourneyFare {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub from: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub to: Option<String>,
    #[serde(skip_serializing_if = "std::ops::Not::not")]
    pub both_ways: bool,
    #[serde(flatten)]
    pub ticket: Ticket,
}

#[derive(Serialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Ticket {
    pub name: String,
    pub amount: f64,
    pub currency: String,
    pub media: Vec<JourneyFareMedia>,
}

#[derive(Serialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JourneyFareZone {
    pub id: String,
    pub name: String,
}

#[derive(Serialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JourneyFareCall {
    pub stop_order: u32,
    pub zone_ids: Vec<String>,
}

#[derive(Serialize, Clone, PartialEq, Debug)]
#[serde(rename_all = "camelCase")]
pub struct JourneyFares {
    pub zones: Vec<JourneyFareZone>,
    pub calls: Vec<JourneyFareCall>,
    pub fares: Vec<JourneyFare>,
}

type ZonePair = (Option<u32>, Option<u32>);

impl Fares {
    pub fn of_journey(&self, st: &StaticGtfs, trip: &Trip, calls: &[Call], time_zone: &str) -> Option<JourneyFares> {
        let network = self.network_of_route.get(&*st.route_of(trip).id).map(String::as_str);
        let rules = self.rules_of_network(network);
        if rules.is_empty() {
            return None;
        }

        let zones: Vec<Vec<Option<u32>>> = calls.iter().map(|call| self.zones_of(st.stop(call.stop))).collect();
        let boarding: Vec<Vec<bool>> =
            calls.iter().map(|call| self.active_timeframes(&st.services, call.aimed_departure, time_zone)).collect();
        let alighting: Vec<Vec<bool>> =
            calls.iter().map(|call| self.active_timeframes(&st.services, call.aimed_arrival, time_zone)).collect();

        let mut known: HashMap<(ZonePair, &[bool], &[bool]), Option<Ticket>> = HashMap::new();
        let mut priced: Vec<(ZonePair, bool, Ticket)> = Vec::new();
        for (from, origin) in calls.iter().enumerate() {
            if origin.status == CallStatus::Skipped || origin.flags & NO_PICKUP != 0 {
                continue;
            }
            for (to, destination) in calls.iter().enumerate().skip(from + 1) {
                if destination.status == CallStatus::Skipped || destination.flags & NO_DROP_OFF != 0 {
                    continue;
                }
                let mut best: Option<(ZonePair, &Ticket)> = None;
                let pairs = zones[from].iter().flat_map(|&a| zones[to].iter().map(move |&b| (a, b)));
                let pairs: Vec<ZonePair> = pairs.collect();
                for &pair in &pairs {
                    known
                        .entry((pair, &boarding[from], &alighting[to]))
                        .or_insert_with(|| self.ticket(&rules, pair, &boarding[from], &alighting[to]));
                }
                for pair in pairs {
                    if let Some(ticket) = &known[&(pair, boarding[from].as_slice(), alighting[to].as_slice())]
                        && best.is_none_or(|(_, cheapest)| ticket.amount < cheapest.amount)
                    {
                        best = Some((pair, ticket));
                    }
                }
                if let Some((pair, ticket)) = best
                    && !priced.iter().any(|(known, both_ways, other)| {
                        (*known == pair || (*both_ways && *known == (pair.1, pair.0))) && other == ticket
                    })
                {
                    let back = self.ticket(&rules, (pair.1, pair.0), &boarding[from], &alighting[to]);
                    priced.push((pair, back.as_ref() == Some(ticket), ticket.clone()));
                }
            }
        }

        let (_, _, first) = priced.first()?;
        let mut used: Vec<u32> = Vec::new();
        for zone in priced.iter().flat_map(|((from, to), _, _)| [*from, *to]).flatten() {
            if !used.contains(&zone) {
                used.push(zone);
            }
        }
        if used.is_empty() || (used.len() > 1 && priced.iter().all(|(_, _, ticket)| ticket == first)) {
            let fares = vec![JourneyFare { from: None, to: None, both_ways: true, ticket: first.clone() }];
            return Some(JourneyFares { zones: Vec::new(), calls: Vec::new(), fares });
        }

        let id_of = |zone: u32| self.zones[zone as usize].id.clone();
        Some(JourneyFares {
            zones: used
                .iter()
                .map(|&zone| JourneyFareZone { id: id_of(zone), name: self.zones[zone as usize].name.clone() })
                .collect(),
            calls: calls
                .iter()
                .zip(&zones)
                .map(|(call, zones)| JourneyFareCall {
                    stop_order: call.sequence,
                    zone_ids: zones
                        .iter()
                        .flatten()
                        .filter(|zone| used.contains(zone))
                        .map(|&zone| id_of(zone))
                        .collect(),
                })
                .collect(),
            fares: priced
                .into_iter()
                .map(|((from, to), both_ways, ticket)| JourneyFare {
                    from: from.map(id_of),
                    to: to.map(id_of),
                    both_ways,
                    ticket,
                })
                .collect(),
        })
    }

    fn rules_of_network(&self, network: Option<&str>) -> Vec<&FareLegRule> {
        let is_listed = network.is_some_and(|id| self.rules.iter().any(|rule| rule.network.as_deref() == Some(id)));
        self.rules
            .iter()
            .filter(|rule| match rule.network.as_deref() {
                Some(id) => network == Some(id),
                None => self.has_priorities || !is_listed,
            })
            .collect()
    }

    fn zones_of(&self, stop: &Stop) -> Vec<Option<u32>> {
        self.zones_of_stop
            .get(&*stop.id)
            .or_else(|| self.zones_of_stop.get(stop.parent_station_id.as_deref()?))
            .map_or_else(|| vec![None], |zones| zones.iter().copied().map(Some).collect())
    }

    fn active_timeframes(&self, services: &[Service], epoch_ms: i64, time_zone: &str) -> Vec<bool> {
        let local_secs = (epoch_ms + offset_ms(time_zone, epoch_ms)).div_euclid(1000);
        let day = Day(local_secs.div_euclid(DAY_SECS) as i32);
        let secs = local_secs.rem_euclid(DAY_SECS);
        self.timeframes
            .iter()
            .map(|group| {
                group.iter().any(|timeframe| {
                    (timeframe.start_secs..timeframe.end_secs).contains(&secs)
                        && services[timeframe.service as usize].runs_on(day)
                })
            })
            .collect()
    }

    fn ticket(&self, rules: &[&FareLegRule], pair: ZonePair, boarding: &[bool], alighting: &[bool]) -> Option<Ticket> {
        let (from, to) = pair;
        let listed_from: HashSet<u32> = rules.iter().filter_map(|rule| rule.from_zone).collect();
        let listed_to: HashSet<u32> = rules.iter().filter_map(|rule| rule.to_zone).collect();
        let zone_matches = |rule: Option<u32>, zone: Option<u32>, listed: &HashSet<u32>| match rule {
            Some(id) => zone == Some(id),
            None => self.has_priorities || zone.is_none_or(|zone| !listed.contains(&zone)),
        };
        let matching: Vec<&&FareLegRule> = rules
            .iter()
            .filter(|rule| {
                zone_matches(rule.from_zone, from, &listed_from)
                    && zone_matches(rule.to_zone, to, &listed_to)
                    && rule.from_timeframe.is_none_or(|group| boarding[group as usize])
                    && rule.to_timeframe.is_none_or(|group| alighting[group as usize])
            })
            .collect();
        let priority = matching.iter().map(|rule| rule.priority).max()?;
        let products: Vec<&FareProduct> = matching
            .iter()
            .filter(|rule| rule.priority == priority)
            .filter_map(|rule| self.products.get(&rule.product))
            .flatten()
            .collect();

        let is_bank_card =
            |product: &&FareProduct| product.media.as_ref().is_some_and(|media| media.kind == FareMediaType::BankCard);
        let cheapest = |a: &&FareProduct, b: &&FareProduct| a.amount.total_cmp(&b.amount);
        let chosen = products
            .iter()
            .copied()
            .filter(is_bank_card)
            .min_by(cheapest)
            .or_else(|| products.iter().copied().min_by(cheapest))?;

        let mut media: Vec<JourneyFareMedia> = Vec::new();
        for product in products.iter().filter(|product| product.name == chosen.name) {
            let Some(accepted) = &product.media else {
                continue;
            };
            let accepted =
                JourneyFareMedia { kind: accepted.kind, name: accepted.name.clone(), amount: product.amount };
            if !media.contains(&accepted) {
                media.push(accepted);
            }
        }
        Some(Ticket { name: chosen.name.clone(), amount: chosen.amount, currency: chosen.currency.clone(), media })
    }
}
