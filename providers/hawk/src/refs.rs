pub fn ref_part(value: &str) -> String {
    value.replace(':', "x")
}

fn join(parts: &[&str]) -> String {
    parts.iter().map(|part| ref_part(part)).collect::<Vec<_>>().join(":")
}

pub fn line_ref(network_ref: &str, line_id: &str) -> String {
    join(&[network_ref, "Line", line_id])
}

pub fn vehicle_ref(network_ref: &str, operator_ref: Option<&str>, number: &str) -> String {
    join(&[network_ref, operator_ref.unwrap_or(""), "Vehicle", number])
}

pub fn vehicle_tracking_id(network_ref: &str, operator_ref: Option<&str>, vehicle_id: &str) -> String {
    join(&[network_ref, operator_ref.unwrap_or(""), "VehicleTracking", vehicle_id])
}
