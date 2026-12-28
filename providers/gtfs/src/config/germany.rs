use std::collections::HashMap;
use std::sync::{Arc, RwLock};

use super::shared::{rt, source};
use super::{Configuration, License};
use crate::static_gtfs::{Route, RouteType, StaticGtfs};

const NO_COLOR: (&str, &str) = ("000000", "FFFFFF");

fn has_color(route: &Route) -> bool {
    (&*route.color, &*route.text_color) != NO_COLOR
}

fn line_id(route: &Route) -> String {
    format!("{}-{}", route.route_type.as_str(), route.name)
}

/// Certains exploitants (ODEG, NEB, DB Regio) complètent le numéro de train par des zéros : `062093` pour le 62093.
fn train_number(short_name: &str) -> Option<String> {
    let number = short_name.trim().trim_start_matches('0');
    (!number.is_empty()).then(|| number.to_owned())
}

/// Le VBB type tous ses bus en 700, que l'import considère comme des cars.
fn coaches_to_buses(gtfs: &mut StaticGtfs) {
    for route in &mut gtfs.routes {
        if route.route_type == RouteType::Coach {
            route.route_type = RouteType::Bus;
        }
    }
}

/// Seule une partie des routes d'une même ligne porte sa couleur, jamais les bus de remplacement.
fn share_line_colors(gtfs: &mut StaticGtfs) {
    let mut colors: HashMap<(u32, Arc<str>), (Box<str>, Box<str>)> = HashMap::new();
    for route in gtfs.routes.iter().filter(|route| has_color(route)) {
        colors
            .entry((route.agency, route.name.clone()))
            .or_insert_with(|| (route.color.clone(), route.text_color.clone()));
    }
    for route in gtfs.routes.iter_mut().filter(|route| !has_color(route)) {
        if let Some((color, text_color)) = colors.get(&(route.agency, route.name.clone())) {
            route.color = color.clone();
            route.text_color = text_color.clone();
        }
    }
}

pub fn configuration() -> Configuration {
    let mut vbb = source(
        "vbb",
        Some(License {
            name: "CC BY 4.0".to_owned(),
            url: Some("https://creativecommons.org/licenses/by/4.0/".to_owned()),
        }),
        "https://unternehmen.vbb.de/gtfs",
        vec![rt("https://production.gtfsrt.vbb.de/data")],
    );
    vbb.get_network_ref = Box::new(|journey, _, _| Some(format!("VBB-{}", journey?.agency_id())));
    // Hors du ferroviaire, `trip_short_name` n'est qu'un numéro de course interne à l'exploitant.
    vbb.get_mission_code = Some(Box::new(|journey, _| {
        let journey = journey?;
        if journey.route_type() != RouteType::Rail {
            return None;
        }
        train_number(journey.trip().short_name.as_deref()?)
    }));

    // Une ligne est éclatée en plusieurs routes (quatre pour la S1) : elles partagent une référence tirée
    // du mode et du numéro. Le mode distingue la ligne de ses bus de remplacement, qui portent son numéro.
    let line_ids: Arc<RwLock<HashMap<String, String>>> = Arc::default();
    let ids = line_ids.clone();
    vbb.gtfs.post_load = Some(Box::new(move |gtfs| {
        coaches_to_buses(gtfs);
        share_line_colors(gtfs);
        // Complété et non remplacé : l'ancien GTFS sert encore pendant l'import du nouveau.
        ids.write().unwrap().extend(gtfs.routes.iter().map(|route| (route.id.to_string(), line_id(route))));
    }));
    vbb.map_line_ref = Some(Box::new(move |route_id| {
        line_ids.read().unwrap().get(route_id).cloned().unwrap_or_else(|| route_id.to_owned())
    }));

    Configuration { id: "germany", compute_delay_ms: 30_000, sources: vec![vbb] }
}
