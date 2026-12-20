use crate::util::js::ref_part;

fn join(parts: &[&str]) -> String {
    parts.iter().map(|part| ref_part(part)).collect::<Vec<_>>().join(":")
}

pub fn line_ref(network_ref: &str, line_id: &str) -> String {
    join(&[network_ref, "Line", line_id])
}

pub fn stop_point_ref(network_ref: &str, stop_id: &str) -> String {
    join(&[network_ref, "StopPoint", stop_id])
}

pub fn stop_area_ref(network_ref: &str, area_id: &str) -> String {
    join(&[network_ref, "StopArea", area_id])
}

pub fn service_journey_ref(network_ref: &str, trip_id: &str) -> String {
    join(&[network_ref, "ServiceJourney", trip_id])
}

pub fn vehicle_ref(network_ref: &str, operator_ref: Option<&str>, number: &str) -> String {
    join(&[network_ref, operator_ref.unwrap_or(""), "Vehicle", number])
}

pub fn vehicle_tracking_id(network_ref: &str, operator_ref: Option<&str>, vehicle_id: &str) -> String {
    join(&[network_ref, operator_ref.unwrap_or(""), "VehicleTracking", vehicle_id])
}

pub fn service_block_id(network_ref: &str, operator_ref: Option<&str>, block_id: &str, service_date: &str) -> String {
    join(&[network_ref, operator_ref.unwrap_or(""), "ServiceBlock", block_id, service_date])
}

pub fn service_journey_id(network_ref: &str, operator_ref: Option<&str>, trip_id: &str, service_date: &str) -> String {
    join(&[network_ref, operator_ref.unwrap_or(""), "ServiceJourney", trip_id, service_date])
}

pub fn published_journey_id(journey_id: &str) -> String {
    journey_id.replace('/', "_")
}

pub fn line_path_ref(line_ref: &str) -> String {
    format!("{line_ref}:LinePath")
}

pub fn route_path_ref(network_ref: &str, source_id: &str, shape_id: &str) -> String {
    join(&[network_ref, "RoutePath", source_id, shape_id])
}

pub fn local_id_of<'a>(reference: &'a str, kind: &str) -> Option<&'a str> {
    let infix = format!(":{kind}:");
    reference.find(&infix).map(|index| &reference[index + infix.len()..])
}

pub fn is_ref_of(reference: &str, kind: &str) -> bool {
    reference.contains(&format!(":{kind}:"))
}

pub fn cancelled_path_ref(network_ref: &str, source_id: &str, trip_id: &str, service_date: &str) -> String {
    join(&[network_ref, "CancelledPath", source_id, trip_id, service_date])
}
