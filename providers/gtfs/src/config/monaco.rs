use super::shared::{constant, licence_ouverte_2, rt, source, split_nth_or_undefined, vehicle_id_from_label};
use super::{Configuration, ExcludeScheduled, Mode};

pub fn configuration() -> Configuration {
    const BASE: &str = "https://kong.apps.data.caas.mc-tech.net/data-platform-api/data/stream-file/s3-data-factory-mc-dropbox-aws/transport_flux/CAM/BUS/GTFS_RT";
    let mut monaco = source(
        "monaco",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/2f510784-2957-48e3-b01c-b0e4f9938da7",
        vec![rt(&format!("{BASE}/VehiclePositions.pb")), rt(&format!("{BASE}/TripUpdates.pb"))],
    );
    monaco.exclude_scheduled = ExcludeScheduled::Always;
    monaco.mode = Mode::NoTu;
    monaco.map_vehicle_position = Some(Box::new(vehicle_id_from_label));
    monaco.get_network_ref = constant("MONACO");
    monaco.map_line_ref = Some(Box::new(|line_ref| split_nth_or_undefined(line_ref, "-", 1)));
    monaco.map_stop_ref = Some(Box::new(|stop_ref| split_nth_or_undefined(stop_ref, "-", 1)));

    Configuration { id: "monaco", compute_delay_ms: 30_000, sources: vec![monaco] }
}
