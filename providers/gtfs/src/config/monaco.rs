use super::shared::{constant, licence_ouverte_2, split_nth_or_undefined, vehicle_id_from_label};
use super::{Configuration, ExcludeScheduled, Mode, RealtimeResource, SourceOptions};

pub fn configuration() -> Configuration {
    const BASE: &str = "https://kong.apps.data.caas.mc-tech.net/data-platform-api/data/stream-file/s3-data-factory-mc-dropbox-aws/transport_flux/CAM/BUS/GTFS_RT";
    let mut monaco =
        SourceOptions::new("monaco", "https://www.data.gouv.fr/api/1/datasets/r/2f510784-2957-48e3-b01c-b0e4f9938da7");
    monaco.license = licence_ouverte_2();
    monaco.realtime_resources = vec![
        RealtimeResource::new(&format!("{BASE}/VehiclePositions.pb")),
        RealtimeResource::new(&format!("{BASE}/TripUpdates.pb")),
    ];
    monaco.exclude_scheduled = ExcludeScheduled::Always;
    monaco.mode = Mode::NoTu;
    monaco.map_vehicle_position = Some(Box::new(|vehicle, _| Some(vehicle_id_from_label(vehicle))));
    monaco.get_network_ref = constant("MONACO");
    monaco.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 1)));
    monaco.map_stop_ref = Some(Box::new(|stop_ref| split_nth_or_undefined(stop_ref, "-", 1)));

    Configuration {
        id: "monaco",
        compute_delay_ms: 30_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![monaco],
    }
}
