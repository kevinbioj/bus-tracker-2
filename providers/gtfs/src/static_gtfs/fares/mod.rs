pub mod attributes;
pub mod leg_rules;

use serde::Serialize;

use crate::journeys::journey::Call;
use crate::static_gtfs::{StaticGtfs, Trip};
use attributes::FareAttributes;
use leg_rules::FareLegRules;

pub enum Fares {
    LegRules(FareLegRules),
    Attributes(FareAttributes),
}

impl Fares {
    pub fn of_journey(&self, st: &StaticGtfs, trip: &Trip, calls: &[Call], time_zone: &str) -> Option<JourneyFares> {
        match self {
            Fares::LegRules(fares) => fares.of_journey(st, trip, calls, time_zone),
            Fares::Attributes(fares) => fares.of_journey(st, trip, calls),
        }
    }
}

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

pub struct FareZone {
    pub id: String,
    pub name: String,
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
type PricedPair = (ZonePair, bool, Ticket);

fn assemble(
    fare_zones: &[FareZone],
    calls: &[Call],
    call_zones: &[Vec<Option<u32>>],
    priced: Vec<PricedPair>,
) -> Option<JourneyFares> {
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

    let id_of = |zone: u32| fare_zones[zone as usize].id.clone();
    Some(JourneyFares {
        zones: used
            .iter()
            .map(|&zone| JourneyFareZone { id: id_of(zone), name: fare_zones[zone as usize].name.clone() })
            .collect(),
        calls: calls
            .iter()
            .zip(call_zones)
            .map(|(call, zones)| JourneyFareCall {
                stop_order: call.sequence,
                zone_ids: zones.iter().flatten().filter(|zone| used.contains(zone)).map(|&zone| id_of(zone)).collect(),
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
