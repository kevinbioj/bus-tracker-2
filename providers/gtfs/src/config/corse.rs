use super::shared::{constant, label_vehicle_ref, licence_ouverte_2, no_vehicle_ref, pysae, rt, source};
use super::{Configuration, ExcludeScheduled, Mode, RealtimeResource};
use crate::realtime::rt::TripDescriptor;
use crate::static_gtfs::RouteType;

struct RailLine {
    route_id: &'static str,
    number: &'static str,
    color: &'static str,
    text_color: &'static str,
}

const CFC_LINES: &[RailLine] = &[
    RailLine { route_id: "1", number: "1", color: "0000FF", text_color: "FFFFFF" },
    RailLine { route_id: "11", number: "2", color: "13F00F", text_color: "FFFFFF" },
    RailLine { route_id: "12", number: "3", color: "000000", text_color: "FFFFFF" },
    RailLine { route_id: "13", number: "4", color: "D62BE2", text_color: "000000" },
    RailLine { route_id: "14", number: "5", color: "EAA80F", text_color: "000000" },
];

fn is_train(trip: Option<&TripDescriptor>) -> bool {
    trip.and_then(|trip| trip.route_id.as_deref())
        .is_some_and(|route_id| CFC_LINES.iter().any(|line| line.route_id == route_id))
}

fn realtime() -> Vec<RealtimeResource> {
    vec![
        rt("https://ctc.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/CTC-2298-2048-0876/bin"),
        rt("https://ctc.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/CTC-2298-2048-0876/bin"),
    ]
}

pub fn configuration() -> Configuration {
    let mut sud = source(
        "interurbain-sud",
        licence_ouverte_2(),
        "https://transport-data-gouv-fr-resource-history-prod.cellar-c2.services.clever-cloud.com/83200/83200.20260707.131624.006772.zip",
        realtime(),
    );
    sud.exclude_scheduled = ExcludeScheduled::Always;
    sud.mode = Mode::NoTu;
    sud.get_network_ref = constant("VIA-STRADA");
    label_vehicle_ref(&mut sud);
    sud.map_trip_update = Some(Box::new(|trip_update, _| (!is_train(Some(&trip_update.trip))).then_some(trip_update)));
    sud.map_vehicle_position = Some(Box::new(|vehicle, _| (!is_train(vehicle.trip.as_ref())).then_some(vehicle)));

    let mut cfc = source(
        "cfc",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/69c3db8a-a5fd-471f-b59f-46b9faded381",
        realtime(),
    );
    cfc.exclude_scheduled = ExcludeScheduled::Always;
    cfc.mode = Mode::NoTu;
    cfc.get_network_ref = constant("CFC");
    no_vehicle_ref(&mut cfc);
    cfc.map_trip_update = Some(Box::new(|trip_update, _| is_train(Some(&trip_update.trip)).then_some(trip_update)));
    cfc.map_vehicle_position = Some(Box::new(|mut vehicle, _| {
        if !is_train(vehicle.trip.as_ref()) {
            return None;
        }
        let trip_id = vehicle.trip.as_ref()?.trip_id.clone();
        vehicle.vehicle.as_mut()?.id = trip_id;
        Some(vehicle)
    }));
    cfc.is_valid_journey = Some(Box::new(|journey| {
        if let Some(line) = journey.line.as_mut().filter(|line| line.kind == "UNKNOWN")
            && let Some(known) = CFC_LINES.iter().find(|known| known.route_id == line.number)
        {
            line.number = known.number.to_owned();
            line.kind = RouteType::Rail.as_str();
            line.color = Some(known.color.to_owned());
            line.text_color = Some(known.text_color.to_owned());
        }
        true
    }));

    let mut porto_vecchio = pysae("porto-vecchio", "porto-vecchio", licence_ouverte_2());
    porto_vecchio.get_network_ref = constant("A-CITADINA");

    Configuration { id: "corse", compute_delay_ms: 30_000, sources: vec![sud, cfc, porto_vecchio] }
}
