use super::shared::{last_served_stop_name, licence_ouverte_2};
use super::{Configuration, Mode, RealtimeResource, SourceOptions, StopArrivals};

pub fn configuration() -> Configuration {
    let mut renfe = SourceOptions::new("renfe", "https://gtfs.bus-tracker.fr/renfe.zip");
    renfe.license = licence_ouverte_2();
    renfe.realtime_resources = vec![
        RealtimeResource::new("https://gtfsrt.renfe.com/trip_updates_LD.pb"),
        RealtimeResource::new("https://gtfsrt.renfe.com/vehicle_positions_LD.pb"),
        RealtimeResource::new("https://gtfsrt.renfe.com/alerts.pb"),
    ];
    renfe.mode = Mode::NoTu;
    renfe.has_real_vehicles = Some(false);
    renfe.stop_arrivals = StopArrivals::All;
    renfe.get_ahead_time = Some(Box::new(|_| 600.0));
    renfe.get_network_ref = Box::new(|journey, _, _| {
        Some(
            if journey.is_some_and(|journey| &*journey.route().name == "AVE INT") { "RENFE-FR" } else { "RENFE-ES" }
                .to_owned(),
        )
    });
    renfe.get_destination = Some(last_served_stop_name());
    renfe.get_vehicle_ref = Some(Box::new(|_, journey| journey?.short_name().map(str::to_owned)));

    Configuration {
        id: "renfe",
        compute_delay_ms: 15_000,
        compute_concurrency: 6,
        compute_timeout_ms: None,
        sources: vec![renfe],
    }
}
