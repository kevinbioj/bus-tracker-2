use regex::Regex;

use super::shared::{constant, odbl};
use super::{Configuration, Mode, RealtimeResource, SourceOptions};

pub fn configuration() -> Configuration {
    let mut montpellier = SourceOptions::new("montpellier", "https://gtfs.bus-tracker.fr/tam.zip");
    montpellier.license = odbl();
    montpellier.realtime_resources = vec![
        RealtimeResource::polled("https://gtfsproxy.e-tam.fr/COMMON/TripUpdate.pb", 30_000),
        RealtimeResource::new("https://gtfsproxy.e-tam.fr/COMMON/VehiclePosition.pb"),
        RealtimeResource::polled("https://gtfsproxy.e-tam.fr/COMMON/Alert.pb", 120_000),
    ];
    montpellier.mode = Mode::NoTu;
    montpellier.added_trip_shape_matching = true;
    montpellier.get_network_ref = constant("TAM");
    montpellier.map_line_ref = Some(Box::new(|line_ref| line_ref.strip_prefix("S_").unwrap_or(line_ref).to_owned()));
    let tram_trip = Regex::new(r"^U_([0-9]+)-[A-Za-z0-9_]+-T[0-9]+-[0-9]+-[0-9]{6}$").unwrap();
    montpellier.map_trip_update = Some(Box::new(move |mut trip_update, _| {
        let trip_id = trip_update.trip.trip_id.as_deref().unwrap_or("undefined");
        if let Some(captures) = tram_trip.captures(trip_id) {
            let suffixed = format!("{trip_id}-{}", &captures[1]);
            trip_update.trip.trip_id = Some(suffixed);
        }
        Some(trip_update)
    }));

    Configuration {
        id: "montpellier",
        compute_delay_ms: 10_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![montpellier],
    }
}
