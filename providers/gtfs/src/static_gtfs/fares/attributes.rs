use std::collections::{BTreeSet, HashMap};

use super::{FareZone, JourneyFares, PricedPair, Ticket, ZonePair, assemble};
use crate::journeys::journey::{Call, CallStatus};
use crate::static_gtfs::stop_time_store::{NO_DROP_OFF, NO_PICKUP};
use crate::static_gtfs::{StaticGtfs, Trip};

#[derive(Default)]
pub struct FareRule {
    pub route: Option<String>,
    pub origin: Option<u32>,
    pub destination: Option<u32>,
    pub contains: BTreeSet<u32>,
}

pub struct FareAttribute {
    pub ticket: Ticket,
    pub agency: Option<u32>,
    pub duration_secs: Option<i64>,
    pub rules: Vec<FareRule>,
}

#[derive(Default)]
pub struct FareAttributes {
    pub zones: Vec<FareZone>,
    pub zones_of_stop: HashMap<String, Vec<u32>>,
    pub fares: Vec<FareAttribute>,
}

impl FareRule {
    fn is_zonal(&self) -> bool {
        self.origin.is_some() || self.destination.is_some() || !self.contains.is_empty()
    }

    fn pair_of(&self, from: &[u32], to: &[u32], ride: &[Vec<u32>]) -> Option<ZonePair> {
        if self.origin.is_some_and(|zone| !from.contains(&zone))
            || self.destination.is_some_and(|zone| !to.contains(&zone))
        {
            return None;
        }
        if !self.contains.is_empty() {
            let stays_inside = ride.iter().all(|zones| zones.iter().any(|zone| self.contains.contains(zone)));
            let visits_all = self.contains.iter().all(|zone| ride.iter().any(|zones| zones.contains(zone)));
            if !stays_inside || !visits_all {
                return None;
            }
        }
        if !self.is_zonal() {
            return Some((None, None));
        }
        let known = |zones: &[u32], own: Option<u32>| {
            own.or_else(|| zones.iter().copied().find(|zone| self.contains.contains(zone)))
                .or_else(|| zones.first().copied())
        };
        Some((known(from, self.origin), known(to, self.destination)))
    }
}

impl FareAttributes {
    pub fn of_journey(&self, st: &StaticGtfs, trip: &Trip, calls: &[Call]) -> Option<JourneyFares> {
        let route = st.route_of(trip);
        let mut applicable: Vec<(&FareAttribute, Vec<&FareRule>)> = self
            .fares
            .iter()
            .filter(|fare| fare.agency.is_none_or(|agency| agency == route.agency))
            .map(|fare| {
                let is_concerned = |rule: &&FareRule| rule.route.as_deref().is_none_or(|id| id == &*route.id);
                (fare, fare.rules.iter().filter(is_concerned).collect::<Vec<_>>())
            })
            .filter(|(fare, rules)| fare.rules.is_empty() || !rules.is_empty())
            .collect();
        let is_dedicated = |rules: &[&FareRule]| rules.iter().any(|rule| rule.route.is_some());
        if applicable.iter().any(|(_, rules)| is_dedicated(rules)) {
            applicable.retain(|(_, rules)| is_dedicated(rules));
        }

        let zones: Vec<Vec<u32>> = calls
            .iter()
            .map(|call| self.zones_of_stop.get(&*st.stop(call.stop).id).cloned().unwrap_or_default())
            .collect();
        let served: Vec<usize> = (0..calls.len()).filter(|&index| calls[index].status != CallStatus::Skipped).collect();
        let mut priced: Vec<PricedPair> = Vec::new();
        for (position, &from) in served.iter().enumerate() {
            if calls[from].flags & NO_PICKUP != 0 {
                continue;
            }
            let mut ride = vec![zones[from].clone()];
            for &to in &served[position + 1..] {
                ride.push(zones[to].clone());
                if calls[to].flags & NO_DROP_OFF != 0 {
                    continue;
                }
                let duration_secs = (calls[to].aimed_arrival - calls[from].aimed_departure) / 1000;
                let (pair, ticket) = cheapest(&applicable, &zones[from], &zones[to], &ride, duration_secs)?;
                let is_known = priced.iter().any(|(known, both_ways, other)| {
                    (*known == pair || (*both_ways && *known == (pair.1, pair.0))) && other == ticket
                });
                if !is_known {
                    let back = cheapest(&applicable, &zones[to], &zones[from], &ride, duration_secs);
                    priced.push((pair, back.is_some_and(|(_, back)| back == ticket), ticket.clone()));
                }
            }
        }

        let call_zones: Vec<Vec<Option<u32>>> =
            zones.into_iter().map(|zones| zones.into_iter().map(Some).collect()).collect();
        assemble(&self.zones, calls, &call_zones, priced)
    }
}

fn cheapest<'a>(
    applicable: &[(&'a FareAttribute, Vec<&FareRule>)],
    from: &[u32],
    to: &[u32],
    ride: &[Vec<u32>],
    duration_secs: i64,
) -> Option<(ZonePair, &'a Ticket)> {
    applicable
        .iter()
        .filter_map(|(fare, rules)| {
            let pair = if fare.rules.is_empty() {
                Some((None, None))
            } else {
                rules.iter().find_map(|rule| rule.pair_of(from, to, ride))
            };
            let expires = fare.duration_secs.is_some_and(|limit| duration_secs > limit);
            pair.map(|pair| (expires, pair, &fare.ticket))
        })
        .min_by(|a, b| a.0.cmp(&b.0).then(a.2.amount.total_cmp(&b.2.amount)))
        .map(|(_, pair, ticket)| (pair, ticket))
}
