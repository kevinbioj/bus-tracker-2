use std::collections::{HashMap, HashSet};
use std::sync::OnceLock;
use std::time::Duration;

use redis::aio::ConnectionManager;
use regex::Regex;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};

use crate::config::License;
use crate::config::shared::{env_key, env_or_undefined, licence_mobilites, licence_ouverte_2, odbl};
use crate::source::Source;
use crate::util::js::ref_part;
use crate::util::json::to_json;
use crate::util::time::{now_ms, time_zone, zoned_string};

const POLL_MS: i64 = 900_000;
const TTL_SECONDS: u64 = 3_600;
const MAX_STATUS_AGE_MS: i64 = 3_600_000;
const TIMEOUT: Duration = Duration::from_secs(20);

const SNCF_STATUSES_URL: &str = "https://ressources.data.sncf.com/api/explore/v2.1/catalog/datasets/etat-fonctionnement-elevatique-gare/exports/json";
const SNCF_STATIONS_URL: &str = "https://ressources.data.sncf.com/api/explore/v2.1/catalog/datasets/gares-de-voyageurs/exports/json?select=id,codes_uic";
const IDFM_LIFTS_URL: &str =
    "https://data.iledefrance.fr/api/explore/v2.1/catalog/datasets/etat-des-ascenseurs/exports/json";

const STAR_STATUSES_URL: &str =
    "https://data.explore.star.fr/api/explore/v2.1/catalog/datasets/tco-metro-equipements-etat-tr/exports/json";
const STAR_EQUIPMENTS_URL: &str = "https://data.rennesmetropole.fr/api/explore/v2.1/catalog/datasets/equipements-des-stations-de-metro-du-reseau-star/exports/json";

const TCL_OUTAGES_URL: &str =
    "https://data.grandlyon.com/fr/datapusher/ws/rdata/tcl_sytral.tclalerteaccessibilite/all.json?maxfeatures=-1";

const TCAR_EQUIPMENTS_URL: &str = "https://gtfs.bus-tracker.fr/gtfs-rt/tcar/equipments.json";

#[derive(Clone, Copy)]
pub enum EquipmentFeed {
    Sncf,
    Idfm,
    Star,
    Tcar,
    Tcl,
}

impl EquipmentFeed {
    pub fn datasets(self) -> &'static [&'static str] {
        match self {
            EquipmentFeed::Sncf => &[
                "https://ressources.data.sncf.com/explore/dataset/etat-fonctionnement-elevatique-gare/",
                "https://ressources.data.sncf.com/explore/dataset/gares-de-voyageurs/",
            ],
            EquipmentFeed::Idfm => &["https://data.iledefrance.fr/explore/dataset/etat-des-ascenseurs/"],
            EquipmentFeed::Star => &[
                "https://data.explore.star.fr/explore/dataset/tco-metro-equipements-etat-tr/",
                "https://data.rennesmetropole.fr/explore/dataset/equipements-des-stations-de-metro-du-reseau-star/",
            ],
            EquipmentFeed::Tcar => &[TCAR_EQUIPMENTS_URL],
            EquipmentFeed::Tcl => &[
                "https://data.grandlyon.com/portail/fr/jeux-de-donnees/alerte-accessibilite-reseau-transports-commun-lyonnais/info",
            ],
        }
    }

    pub fn license(self) -> Option<License> {
        match self {
            EquipmentFeed::Sncf | EquipmentFeed::Star => odbl(),
            EquipmentFeed::Idfm | EquipmentFeed::Tcl => licence_mobilites(),
            EquipmentFeed::Tcar => licence_ouverte_2(),
        }
    }

    pub fn is_authenticated(self) -> bool {
        matches!(self, EquipmentFeed::Tcl)
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Deserialize, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum EquipmentType {
    Elevator,
    Escalator,
    MovingWalkway,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Deserialize, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum EquipmentStatus {
    InService,
    OutOfService,
    Unknown,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Deserialize, Serialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum OutageCause {
    Failure,
    Works,
    Maintenance,
    Vandalism,
}

#[derive(Debug, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Equipment {
    id: String,
    #[serde(rename = "type")]
    kind: EquipmentType,
    status: EquipmentStatus,
    #[serde(skip_serializing_if = "Option::is_none")]
    name: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    description: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    cause: Option<OutageCause>,
    #[serde(skip_serializing_if = "Option::is_none")]
    expected_return_at: Option<String>,
    #[serde(skip_serializing_if = "Vec::is_empty")]
    stop_point_refs: Vec<String>,
}

type EquipmentsByArea = HashMap<String, Vec<Equipment>>;

#[derive(Deserialize)]
pub struct SncfEquipment {
    gareid: Option<String>,
    id: String,
    libelle: Option<String>,
    localisationdescriptive: Option<String>,
    etat_de_fonctionnement: Option<String>,
}

#[derive(Deserialize)]
pub struct SncfStation {
    id: Option<String>,
    codes_uic: Option<String>,
}

#[derive(Deserialize)]
pub struct IdfmLift {
    zdcid: Option<String>,
    liftid: String,
    liftstatus: Option<String>,
    liftsituation: Option<String>,
    liftdirection: Option<String>,
}

#[derive(Deserialize)]
pub struct StarStatus {
    idequipement: String,
    etat: Option<Vec<String>>,
}

#[derive(Deserialize)]
pub struct StarEquipment {
    id: String,
    #[serde(rename = "type")]
    kind: Option<String>,
    nom: Option<String>,
    idstation: Option<String>,
    stop_id: Option<String>,
}

#[derive(Deserialize)]
struct TcarEquipments {
    equipments: Vec<TcarEquipment>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TcarEquipment {
    id: String,
    #[serde(rename = "type")]
    kind: EquipmentType,
    stop_id: String,
    #[serde(default)]
    platform_ids: Vec<String>,
    name: String,
    status: EquipmentStatus,
    cause: Option<OutageCause>,
    description: Option<String>,
}

#[derive(Deserialize)]
struct TclOutages {
    values: Vec<TclOutage>,
}

#[derive(Deserialize)]
pub struct TclOutage {
    code_lieu: Option<i64>,
    code_equipement: Option<i64>,
    type_equipement: Option<String>,
    equipement: Option<String>,
    cause: Option<String>,
    consequence: Option<String>,
    fin_indispo: Option<String>,
}

fn cleaned(text: Option<&str>) -> Option<String> {
    let text = text?.split_whitespace().collect::<Vec<_>>().join(" ");
    (!text.is_empty()).then_some(text)
}

fn sncf_type(label: &str) -> EquipmentType {
    static ESCALATOR: OnceLock<Regex> = OnceLock::new();
    let escalator = ESCALATOR.get_or_init(|| Regex::new(r"(?i)^\s*esc").unwrap());
    if escalator.is_match(label) {
        EquipmentType::Escalator
    } else if label.trim_start().to_lowercase().starts_with("trottoir") {
        EquipmentType::MovingWalkway
    } else {
        EquipmentType::Elevator
    }
}

fn sncf_name(label: &str) -> Option<String> {
    static PREFIX: OnceLock<Regex> = OnceLock::new();
    let prefix =
        PREFIX.get_or_init(|| Regex::new(r"(?i)^(ascenseur|esc\w*[ .]m[eé]c\w*|trottoir roul\w*)\.?\s*-\s*").unwrap());
    cleaned(Some(&prefix.replace(label.trim(), "")))
}

pub fn sncf_equipments(equipments: Vec<SncfEquipment>, stations: Vec<SncfStation>) -> EquipmentsByArea {
    let uic_codes: HashMap<String, Vec<String>> = stations
        .into_iter()
        .filter_map(|station| {
            let codes = station.codes_uic?.split(';').map(|code| code.trim().to_owned()).collect();
            Some((station.id?, codes))
        })
        .collect();
    let mut by_area = EquipmentsByArea::new();
    for equipment in equipments {
        let Some(codes) = equipment.gareid.as_ref().and_then(|id| uic_codes.get(id)) else {
            continue;
        };
        let label = equipment.libelle.as_deref().unwrap_or_default();
        for code in codes {
            by_area.entry(format!("StopArea:OCE{code}")).or_default().push(Equipment {
                id: equipment.id.clone(),
                kind: sncf_type(label),
                status: match equipment.etat_de_fonctionnement.as_deref() {
                    Some("OK") => EquipmentStatus::InService,
                    Some("KO") => EquipmentStatus::OutOfService,
                    _ => EquipmentStatus::Unknown,
                },
                name: cleaned(equipment.localisationdescriptive.as_deref()).or_else(|| sncf_name(label)),
                description: None,
                cause: None,
                expected_return_at: None,
                stop_point_refs: Vec::new(),
            });
        }
    }
    by_area
}

pub fn idfm_equipments(lifts: Vec<IdfmLift>) -> EquipmentsByArea {
    let mut by_area = EquipmentsByArea::new();
    for lift in lifts {
        let Some(area) = lift.zdcid else {
            continue;
        };
        let direction = cleaned(lift.liftdirection.as_deref());
        let situation = cleaned(lift.liftsituation.as_deref());
        let (name, description) = match direction {
            Some(direction) => (Some(direction), situation),
            None => (situation, None),
        };
        by_area.entry(format!("IDFM:{area}")).or_default().push(Equipment {
            id: lift.liftid,
            kind: EquipmentType::Elevator,
            status: match lift.liftstatus.as_deref() {
                Some("available") => EquipmentStatus::InService,
                Some("notavailable") => EquipmentStatus::OutOfService,
                _ => EquipmentStatus::Unknown,
            },
            name,
            description,
            cause: None,
            expected_return_at: None,
            stop_point_refs: Vec::new(),
        });
    }
    by_area
}

fn type_of(label: &str) -> Option<EquipmentType> {
    let label = label.trim().to_lowercase();
    if label.starts_with("ascenseur") {
        Some(EquipmentType::Elevator)
    } else if label.starts_with("escalator") || label.starts_with("escalier m") {
        Some(EquipmentType::Escalator)
    } else {
        None
    }
}

pub fn star_equipments(equipments: Vec<StarEquipment>, statuses: Vec<StarStatus>) -> EquipmentsByArea {
    let statuses: HashMap<String, String> = statuses
        .into_iter()
        .filter_map(|status| Some((status.idequipement, status.etat?.into_iter().next()?)))
        .collect();
    let mut by_area = EquipmentsByArea::new();
    for equipment in equipments {
        let area = equipment.stop_id.or_else(|| Some(format!("7-{}", equipment.idstation?)));
        let (Some(area), Some(kind)) = (area, equipment.kind.as_deref().and_then(type_of)) else {
            continue;
        };
        by_area.entry(area).or_default().push(Equipment {
            kind,
            status: match statuses.get(&equipment.id).map(String::as_str) {
                Some("En fonctionnement") => EquipmentStatus::InService,
                Some("Indisponible") => EquipmentStatus::OutOfService,
                _ => EquipmentStatus::Unknown,
            },
            id: equipment.id,
            name: cleaned(equipment.nom.as_deref()),
            description: None,
            cause: None,
            expected_return_at: None,
            stop_point_refs: Vec::new(),
        });
    }
    by_area
}

pub fn tcar_equipments(equipments: Vec<TcarEquipment>) -> EquipmentsByArea {
    let mut by_area = EquipmentsByArea::new();
    for equipment in equipments {
        by_area.entry(equipment.stop_id).or_default().push(Equipment {
            id: equipment.id,
            kind: equipment.kind,
            status: equipment.status,
            name: Some(equipment.name),
            description: equipment.description,
            cause: equipment.cause,
            expected_return_at: None,
            stop_point_refs: equipment
                .platform_ids
                .iter()
                .map(|id| format!("ASTUCE:StopPoint:{}", ref_part(id)))
                .collect(),
        });
    }
    by_area
}

fn capitalized(text: String) -> String {
    let mut characters = text.chars();
    characters.next().map(|first| first.to_uppercase().chain(characters).collect()).unwrap_or_default()
}

fn tcl_cause(cause: &str) -> Option<OutageCause> {
    let cause = cause.to_lowercase();
    [
        ("panne", OutageCause::Failure),
        ("travaux", OutageCause::Works),
        ("entretien", OutageCause::Maintenance),
        ("vandalisme", OutageCause::Vandalism),
    ]
    .into_iter()
    .find_map(|(word, value)| cause.contains(word).then_some(value))
}

fn paris_time(text: &str) -> Option<String> {
    let datetime = text.parse::<jiff::civil::DateTime>().ok()?;
    let timestamp = time_zone("Europe/Paris").to_ambiguous_timestamp(datetime).compatible().ok()?;
    Some(zoned_string(timestamp.as_millisecond(), "Europe/Paris"))
}

pub fn tcl_equipments(outages: Vec<TclOutage>) -> EquipmentsByArea {
    let mut by_area = EquipmentsByArea::new();
    for outage in outages {
        let (Some(station), Some(id)) = (outage.code_lieu, outage.code_equipement) else {
            continue;
        };
        let kind = match outage.type_equipement.as_deref() {
            Some("ASCENSEUR") => EquipmentType::Elevator,
            Some("ESCALIER")
                if outage
                    .equipement
                    .as_deref()
                    .is_some_and(|name| name.trim().to_lowercase().starts_with("trottoir")) =>
            {
                EquipmentType::MovingWalkway
            }
            Some("ESCALIER") => EquipmentType::Escalator,
            _ => continue,
        };
        by_area.entry(format!("S{station}")).or_default().push(Equipment {
            id: id.to_string(),
            kind,
            status: EquipmentStatus::OutOfService,
            name: cleaned(outage.equipement.as_deref()).map(capitalized),
            description: cleaned(outage.consequence.as_deref()).filter(|consequence| consequence != "."),
            cause: outage.cause.as_deref().and_then(tcl_cause),
            expected_return_at: outage.fin_indispo.as_deref().and_then(paris_time),
            stop_point_refs: Vec::new(),
        });
    }
    by_area
}

async fn fetch<T: DeserializeOwned>(href: &str) -> anyhow::Result<T> {
    read(href, crate::http::get(href)).await
}

async fn read<T: DeserializeOwned>(href: &str, request: reqwest::RequestBuilder) -> anyhow::Result<T> {
    let response = request.timeout(TIMEOUT).send().await?;
    if !response.status().is_success() {
        anyhow::bail!("Unable to get equipments from '{href}' (status {}).", response.status().as_u16());
    }
    Ok(serde_json::from_slice(&response.bytes().await?)?)
}

async fn load(feed: EquipmentFeed) -> anyhow::Result<EquipmentsByArea> {
    Ok(match feed {
        EquipmentFeed::Sncf => {
            let (equipments, stations) = tokio::try_join!(fetch(SNCF_STATUSES_URL), fetch(SNCF_STATIONS_URL))?;
            sncf_equipments(equipments, stations)
        }
        EquipmentFeed::Star => {
            let mut request = crate::http::get(STAR_STATUSES_URL);
            if let Some(key) = env_key("STAR_API_KEY") {
                request = request.header("Authorization", format!("Apikey {key}"));
            }
            let (equipments, statuses) =
                tokio::try_join!(fetch(STAR_EQUIPMENTS_URL), read(STAR_STATUSES_URL, request))?;
            star_equipments(equipments, statuses)
        }
        EquipmentFeed::Tcar => tcar_equipments(fetch::<TcarEquipments>(TCAR_EQUIPMENTS_URL).await?.equipments),
        EquipmentFeed::Tcl => {
            let request = crate::http::get(TCL_OUTAGES_URL)
                .basic_auth(env_or_undefined("GRANDLYON_USERNAME"), env_key("GRANDLYON_PASSWORD"));
            tcl_equipments(read::<TclOutages>(TCL_OUTAGES_URL, request).await?.values)
        }
        EquipmentFeed::Idfm => idfm_equipments(fetch(IDFM_LIFTS_URL).await?),
    })
}

pub fn equipments_by_ref<'a>(
    equipments: &'a EquipmentsByArea,
    stop_area_refs: &'a [String],
) -> Vec<(&'a str, Vec<&'a Equipment>)> {
    let by_local_id: HashMap<String, &Vec<Equipment>> =
        equipments.iter().map(|(area, equipments)| (ref_part(area), equipments)).collect();
    stop_area_refs
        .iter()
        .filter_map(|reference| {
            let (_, local_id) = reference.split_once(":StopArea:")?;
            let mut equipments: Vec<&Equipment> = by_local_id.get(local_id)?.iter().collect();
            equipments.sort_by(|a, b| (a.kind, &a.name, &a.id).cmp(&(b.kind, &b.name, &b.id)));
            Some((reference.as_str(), equipments))
        })
        .collect()
}

pub fn forget_statuses(equipments: &mut EquipmentsByArea) {
    for equipment in equipments.values_mut().flatten() {
        equipment.status = EquipmentStatus::Unknown;
        if equipment.cause.take().is_some() {
            equipment.description = None;
        }
        equipment.expected_return_at = None;
    }
}

#[derive(Default)]
pub struct EquipmentPublisher {
    attempted_at_ms: i64,
    loaded_at_ms: i64,
    equipments: EquipmentsByArea,
    published: Option<HashSet<String>>,
}

impl EquipmentPublisher {
    pub fn reset(&mut self) {
        self.attempted_at_ms = 0;
    }

    pub async fn publish(&mut self, redis: &mut ConnectionManager, source: &Source) {
        let Some(feed) = source.options.equipments else {
            return;
        };
        let stop_area_refs = source.state.lock().unwrap().stop_area_refs.clone();
        if stop_area_refs.is_empty() || now_ms() - self.attempted_at_ms < POLL_MS {
            return;
        }
        self.attempted_at_ms = now_ms();
        match load(feed).await {
            Ok(equipments) => {
                self.equipments = equipments;
                self.loaded_at_ms = now_ms();
            }
            Err(error) => {
                source.log.error("Failed to load equipments", Some(&error));
                if now_ms() - self.loaded_at_ms > MAX_STATUS_AGE_MS {
                    forget_statuses(&mut self.equipments);
                }
            }
        }
        let equipments = equipments_by_ref(&self.equipments, &stop_area_refs);
        let current: HashSet<String> = equipments.iter().map(|(reference, _)| reference.to_string()).collect();
        let removed: Vec<&String> =
            self.published.iter().flatten().filter(|reference| !current.contains(*reference)).collect();
        if let Err(error) = store(redis, &equipments, &removed).await {
            source.log.error("Failed to publish equipments", Some(&error));
            return;
        }
        if self.published.as_ref() != Some(&current) {
            source.log.info(&format!("Published equipments of {} stop areas", current.len()));
        }
        self.published = Some(current);
    }
}

async fn store(
    redis: &mut ConnectionManager,
    equipments: &[(&str, Vec<&Equipment>)],
    removed: &[&String],
) -> redis::RedisResult<()> {
    if equipments.is_empty() && removed.is_empty() {
        return Ok(());
    }
    let mut pipe = redis::pipe();
    for (reference, equipments) in equipments {
        pipe.cmd("SET")
            .arg(format!("{reference}:StopEquipments"))
            .arg(to_json(equipments))
            .arg("EX")
            .arg(TTL_SECONDS)
            .ignore();
    }
    for reference in removed {
        pipe.cmd("DEL").arg(format!("{reference}:StopEquipments")).ignore();
    }
    pipe.query_async(redis).await
}
