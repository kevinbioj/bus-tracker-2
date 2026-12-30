use super::shared::{constant, licence_ouverte_1, rt, rt_polled, source};
use super::{Configuration, ExcludeScheduled, Mode};
use crate::journeys::journey::CallStatus;
use crate::util::js::js_number;

pub fn configuration() -> Configuration {
    const KEY: &str = "opendata-bordeaux-metropole-flux-gtfs-rt";
    let mut bordeaux = source(
        "bordeaux",
        licence_ouverte_1(),
        &format!("https://bdx.mecatran.com/utw/ws/gtfsfeed/static/bordeaux?apiKey={KEY}"),
        vec![
            rt(&format!("https://bdx.mecatran.com/utw/ws/gtfsfeed/vehicles/bordeaux?apiKey={KEY}")),
            rt(&format!("https://bdx.mecatran.com/utw/ws/gtfsfeed/realtime/bordeaux?apiKey={KEY}")),
            rt_polled(&format!("https://bdx.mecatran.com/utw/ws/gtfsfeed/alerts/bordeaux?apiKey={KEY}"), 120_000),
        ],
    );
    bordeaux.mode = Mode::NoTu;
    bordeaux.exclude_scheduled = ExcludeScheduled::Always;
    bordeaux.get_network_ref = constant("TBM");
    bordeaux.gtfs.map_fare = Some(Box::new(|name| {
        let name =
            ["BSC - ", "CSC - ", "MTICKET - "].iter().find_map(|prefix| name.strip_prefix(prefix)).unwrap_or(name);
        (!name.starts_with("PARKING")).then(|| name.to_owned())
    }));
    bordeaux.get_vehicle_ref = Some(Box::new(|vehicle, _| {
        let vehicle = vehicle?;
        let id = vehicle.id.as_deref().unwrap_or_default();
        if id.starts_with("ineo") {
            return id.split(':').nth(1).map(str::to_owned);
        }
        let label = vehicle.label.as_deref()?;
        if js_number(label).is_nan() { None } else { Some(label.to_owned()) }
    }));
    bordeaux.get_destination = Some(Box::new(|journey, _| {
        let journey = journey?;
        let calls = journey.calls();
        match calls.last() {
            None => journey.headsign().map(str::to_owned),
            Some(last) if last.status == CallStatus::Scheduled => journey.headsign().map(str::to_owned),
            Some(_) => Some(
                calls
                    .iter()
                    .rev()
                    .find(|call| call.status == CallStatus::Scheduled)
                    .map(|call| journey.stop_name(call))
                    .unwrap_or_else(|| "HAUT  LE  PIED".to_owned()),
            ),
        }
    }));

    Configuration { id: "bordeaux", compute_delay_ms: 30_000, sources: vec![bordeaux] }
}
