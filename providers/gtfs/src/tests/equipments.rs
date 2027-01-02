use serde_json::{Value, json};

use super::support::{at, realtime_source};
use crate::data_sources::build_manifest;
use crate::equipments::{
    EquipmentFeed, equipments_by_ref, forget_statuses, idfm_equipments, sncf_equipments, star_equipments,
    tcar_equipments, tcl_equipments,
};

fn refs(values: &[&str]) -> Vec<String> {
    values.iter().map(|value| value.to_string()).collect()
}

#[test]
fn attaches_sncf_equipments_to_every_uic_code_of_their_station() {
    let equipments = serde_json::from_value(json!([
        { "gareid": "a", "id": "2", "libelle": "esc mec - Quai 1", "localisationdescriptive": " Hall /  Voie 1 ", "etat_de_fonctionnement": "KO" },
        { "gareid": "a", "id": "1", "libelle": "Ascenseur - Quai 2 Voie 1", "localisationdescriptive": null, "etat_de_fonctionnement": "OK" },
        { "gareid": "a", "id": "3", "libelle": "Trottoir roul - Parking", "localisationdescriptive": null, "etat_de_fonctionnement": "INCONNU" },
        { "gareid": "unknown", "id": "4", "libelle": "Ascenseur", "localisationdescriptive": null, "etat_de_fonctionnement": "OK" },
    ]))
    .unwrap();
    let stations = serde_json::from_value(json!([{ "id": "a", "codes_uic": "87000001;87000002" }])).unwrap();
    let stop_area_refs = refs(&[
        "SNCF-1:StopArea:StopAreaxOCE87000001",
        "SNCF-2:StopArea:StopAreaxOCE87000002",
        "SNCF-1:StopArea:other",
    ]);
    let equipments = sncf_equipments(equipments, stations);
    let published = equipments_by_ref(&equipments, &stop_area_refs);
    assert_eq!(published.iter().map(|(reference, _)| *reference).collect::<Vec<_>>(), stop_area_refs[..2]);
    let expected = json!([
        { "id": "1", "type": "ELEVATOR", "status": "IN_SERVICE", "name": "Quai 2 Voie 1" },
        { "id": "2", "type": "ESCALATOR", "status": "OUT_OF_SERVICE", "name": "Hall / Voie 1" },
        { "id": "3", "type": "MOVING_WALKWAY", "status": "UNKNOWN", "name": "Parking" },
    ]);
    for (_, equipments) in &published {
        assert_eq!(serde_json::to_value(equipments).unwrap(), expected);
    }
}

#[test]
fn names_idfm_lifts_after_what_they_serve() {
    let lifts = serde_json::from_value(json!([
        { "zdcid": "1", "liftid": "b", "liftstatus": "notavailable", "liftsituation": "Niveau 0", "liftdirection": "Ligne M4  /  Accès 1" },
        { "zdcid": "1", "liftid": "a", "liftstatus": "unknown", "liftsituation": "Niveau -1", "liftdirection": null },
        { "zdcid": null, "liftid": "c", "liftstatus": "available", "liftsituation": null, "liftdirection": null },
    ]))
    .unwrap();
    let stop_area_refs = refs(&["IDFM-METRO:StopArea:IDFMx1"]);
    let equipments = idfm_equipments(lifts);
    let published = equipments_by_ref(&equipments, &stop_area_refs);
    let values: Vec<Value> =
        published.iter().map(|(_, equipments)| serde_json::to_value(equipments).unwrap()).collect();
    assert_eq!(
        values,
        [json!([
            { "id": "b", "type": "ELEVATOR", "status": "OUT_OF_SERVICE", "name": "Ligne M4 / Accès 1", "description": "Niveau 0" },
            { "id": "a", "type": "ELEVATOR", "status": "UNKNOWN", "name": "Niveau -1" },
        ])]
    );
}

#[test]
fn keeps_star_equipments_but_not_their_status_once_it_is_outdated() {
    let equipments = serde_json::from_value(json!([
        { "id": "a", "type": "ASCENSEUR", "nom": "Quai vers La Poterie", "stop_id": "7-15012" },
        { "id": "b", "type": "Escalator", "nom": null, "stop_id": "7-15012" },
        { "id": "c", "type": "Escalier", "nom": "Fixe", "stop_id": "7-15012" },
        { "id": "d", "type": "Ascenseur Parking Relais", "nom": "Ascenseur 1 P+R  Italie", "idstation": "15012", "stop_id": null },
        { "id": "e", "type": "Ascenseur", "nom": "Sans station", "idstation": null, "stop_id": null },
        { "id": "7", "type": null, "nom": null, "idstation": null, "stop_id": null },
    ]))
    .unwrap();
    let statuses = serde_json::from_value(json!([
        { "idequipement": "a", "etat": ["Indisponible"] },
        { "idequipement": "b", "etat": ["En fonctionnement"] },
        { "idequipement": "d", "etat": ["Indisponible"] },
    ]))
    .unwrap();
    let stop_area_refs = refs(&["STAR:StopArea:7-15012"]);
    let mut equipments = star_equipments(equipments, statuses);
    let published = equipments_by_ref(&equipments, &stop_area_refs);
    assert_eq!(
        serde_json::to_value(&published[0].1).unwrap(),
        json!([
            { "id": "d", "type": "ELEVATOR", "status": "OUT_OF_SERVICE", "name": "Ascenseur 1 P+R Italie" },
            { "id": "a", "type": "ELEVATOR", "status": "OUT_OF_SERVICE", "name": "Quai vers La Poterie" },
            { "id": "b", "type": "ESCALATOR", "status": "IN_SERVICE" },
        ])
    );
    forget_statuses(&mut equipments);
    let published = equipments_by_ref(&equipments, &stop_area_refs);
    assert_eq!(
        serde_json::to_value(&published[0].1).unwrap(),
        json!([
            { "id": "d", "type": "ELEVATOR", "status": "UNKNOWN", "name": "Ascenseur 1 P+R Italie" },
            { "id": "a", "type": "ELEVATOR", "status": "UNKNOWN", "name": "Quai vers La Poterie" },
            { "id": "b", "type": "ESCALATOR", "status": "UNKNOWN" },
        ])
    );
}

#[test]
fn reads_tcar_equipments_and_drops_the_outage_details_once_outdated() {
    let equipments = serde_json::from_value(json!([
        { "id": "1CMR6", "type": "ELEVATOR", "stopId": "TCAR:ST:JOFFR", "stopName": "Joffre-Mutualité", "name": "Quai direction Georges Braque / Technopôle", "status": "IN_SERVICE" },
        { "id": "1CMR5", "type": "ELEVATOR", "stopId": "TCAR:ST:JOFFR", "stopName": "Joffre-Mutualité", "platformIds": ["TCAR:JOFFR1"], "name": "Quai direction Boulingrin", "status": "OUT_OF_SERVICE", "cause": "FAILURE", "description": "Autres stations" },
    ]))
    .unwrap();
    let stop_area_refs = refs(&["ASTUCE:StopArea:TCARxSTxJOFFR", "ASTUCE:StopArea:TCARxSTxEUROP"]);
    let mut equipments = tcar_equipments(equipments);
    let published = equipments_by_ref(&equipments, &stop_area_refs);
    assert_eq!(published.len(), 1);
    assert_eq!(
        serde_json::to_value(&published[0].1).unwrap(),
        json!([
            { "id": "1CMR5", "type": "ELEVATOR", "status": "OUT_OF_SERVICE", "name": "Quai direction Boulingrin", "description": "Autres stations", "cause": "FAILURE", "stopPointRefs": ["ASTUCE:StopPoint:TCARxJOFFR1"] },
            { "id": "1CMR6", "type": "ELEVATOR", "status": "IN_SERVICE", "name": "Quai direction Georges Braque / Technopôle" },
        ])
    );
    forget_statuses(&mut equipments);
    let published = equipments_by_ref(&equipments, &stop_area_refs);
    assert_eq!(
        serde_json::to_value(&published[0].1).unwrap(),
        json!([
            { "id": "1CMR5", "type": "ELEVATOR", "status": "UNKNOWN", "name": "Quai direction Boulingrin", "stopPointRefs": ["ASTUCE:StopPoint:TCARxJOFFR1"] },
            { "id": "1CMR6", "type": "ELEVATOR", "status": "UNKNOWN", "name": "Quai direction Georges Braque / Technopôle" },
        ])
    );
}

#[test]
fn lists_only_the_tcl_equipments_that_are_out_of_service() {
    let outages = serde_json::from_value(json!([
        { "code_lieu": 5002, "code_equipement": 421, "type_equipement": "ASCENSEUR", "equipement": "du quai A à la sortie", "consequence": "Liaison impossible", "cause": "Accès fermé pour travaux", "fin_indispo": "2027-07-10 17:30:00" },
        { "code_lieu": 5002, "code_equipement": 422, "type_equipement": "ESCALIER", "equipement": "Quai D", "consequence": "." },
        { "code_lieu": 5002, "code_equipement": 424, "type_equipement": "ESCALIER", "equipement": "trottoir roulant", "consequence": "." },
        { "code_lieu": null, "code_equipement": 423, "type_equipement": "ASCENSEUR", "equipement": "Quai B", "consequence": null },
    ]))
    .unwrap();
    let stop_area_refs = refs(&["TCL:StopArea:S5002", "TCL:StopArea:S5004"]);
    let equipments = tcl_equipments(outages);
    let published = equipments_by_ref(&equipments, &stop_area_refs);
    assert_eq!(published.len(), 1);
    assert_eq!(
        serde_json::to_value(&published[0].1).unwrap(),
        json!([
            { "id": "421", "type": "ELEVATOR", "status": "OUT_OF_SERVICE", "name": "Du quai A à la sortie", "description": "Liaison impossible", "cause": "WORKS", "expectedReturnAt": "2027-07-10T17:30:00+02:00" },
            { "id": "422", "type": "ESCALATOR", "status": "OUT_OF_SERVICE", "name": "Quai D" },
            { "id": "424", "type": "MOVING_WALKWAY", "status": "OUT_OF_SERVICE", "name": "Trottoir roulant" },
        ])
    );
}

#[test]
fn announces_the_equipment_datasets_in_the_manifest() {
    let source = realtime_source(|options| options.equipments = Some(EquipmentFeed::Tcl));
    let manifest = build_manifest("test", &source, at("12:00:00"));
    assert_eq!(manifest["equipmentFeeds"][0]["license"]["name"], "Licence Mobilités");
    assert_eq!(manifest["authenticated"], true);
    let source = realtime_source(|_| {});
    assert!(!build_manifest("test", &source, at("12:00:00")).contains_key("equipmentFeeds"));
}
