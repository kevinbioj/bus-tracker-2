use super::RealtimeResource;
use super::shared::rt;

const TDG_TOKEN: &str = "KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY";

pub fn tdg_resource(id: u32) -> String {
    format!("https://transport.data.gouv.fr/resources/{id}/download?token={TDG_TOKEN}")
}

pub fn tdg_proxy(resource: &str) -> String {
    format!("https://proxy.transport.data.gouv.fr/resource/{resource}?token={TDG_TOKEN}")
}

pub fn bus_tracker_gtfs_rt(network: &str) -> Vec<RealtimeResource> {
    vec![
        rt(&format!("https://gtfs.bus-tracker.fr/gtfs-rt/{network}/trip-updates")),
        rt(&format!("https://gtfs.bus-tracker.fr/gtfs-rt/{network}/vehicle-positions")),
    ]
}
