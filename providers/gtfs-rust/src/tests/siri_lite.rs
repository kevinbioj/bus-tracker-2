use crate::config::siri_lite::{normalize_stop_ref, parse, platforms_by_stop_ref, xml_value};

const PAYLOAD: &str = r#"<?xml version="1.0" encoding="UTF-8"?>
<siri:Siri xmlns:siri="http://www.siri.org.uk/siri" version="2.0">
  <siri:ServiceDelivery>
    <siri:EstimatedTimetableDelivery>
      <siri:EstimatedJourneyVersionFrame>
        <siri:EstimatedVehicleJourney>
          <siri:OriginRef>87721159</siri:OriginRef>
          <siri:TrainNumbers><siri:TrainNumberRef>890004</siri:TrainNumberRef></siri:TrainNumbers>
          <siri:RecordedCalls>
            <siri:RecordedCall>
              <siri:StopPointRef>FR:ScheduledStopPoint::87721159</siri:StopPointRef>
              <siri:Order>1</siri:Order>
              <siri:DeparturePlatformName>D</siri:DeparturePlatformName>
            </siri:RecordedCall>
            <siri:RecordedCall>
              <siri:StopPointRef>FR:ScheduledStopPoint::87721175</siri:StopPointRef>
              <siri:Order>2</siri:Order>
              <siri:ArrivalPlatformName>A</siri:ArrivalPlatformName>
              <siri:DeparturePlatformName>A</siri:DeparturePlatformName>
            </siri:RecordedCall>
          </siri:RecordedCalls>
          <siri:EstimatedCalls>
            <siri:EstimatedCall>
              <siri:StopPointRef>FR:ScheduledStopPoint::87721431</siri:StopPointRef>
              <siri:Order>3</siri:Order>
              <siri:ArrivalPlatformName>B</siri:ArrivalPlatformName>
            </siri:EstimatedCall>
          </siri:EstimatedCalls>
        </siri:EstimatedVehicleJourney>
      </siri:EstimatedJourneyVersionFrame>
    </siri:EstimatedTimetableDelivery>
  </siri:ServiceDelivery>
</siri:Siri>"#;

#[test]
fn normalizes_sncf_and_siri_lite_stop_refs() {
    assert_eq!(normalize_stop_ref("FR:ScheduledStopPoint::87721159"), "87721159");
    assert_eq!(normalize_stop_ref("SNCF:StopPoint:87721159"), "87721159");
    assert_eq!(normalize_stop_ref("SNCF-1:StopPoint:87721159"), "87721159");
}

#[test]
fn indexes_estimated_vehicle_journeys_by_train_number() {
    let journeys = parse(PAYLOAD);
    assert_eq!(journeys.len(), 1);
    assert!(journeys.contains_key("890004"));
}

#[test]
fn prefers_arrival_platforms_for_journeys_and_departure_platforms_for_boards() {
    let journeys = parse(PAYLOAD);
    let journey = &journeys["890004"];
    let arrivals = platforms_by_stop_ref(journey, false);
    let ordered = ["87721159", "87721175", "87721431"].map(|stop| arrivals[stop].clone());
    assert_eq!(ordered, ["D", "A", "B"]);
    let departures = platforms_by_stop_ref(journey, true);
    assert_eq!(departures["87721159"], "D");
    assert_eq!(departures["87721175"], "A");
}

#[test]
fn parses_xml_values_like_fast_xml_parser() {
    assert_eq!(xml_value("012345"), "12345");
    assert_eq!(xml_value(" 1.50 "), "1.5");
    assert_eq!(xml_value("1A"), "1A");
    assert_eq!(xml_value("8E01"), "80");
    assert_eq!(xml_value("0"), "0");
}
