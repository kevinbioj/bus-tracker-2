use std::collections::HashMap;
use std::sync::{Arc, OnceLock, RwLock};
use std::time::Duration;

use quick_xml::Reader;
use quick_xml::events::Event;

use crate::util::js::{js_number, number_to_string};

#[derive(Clone, Default)]
pub struct SiriCall {
    order: Option<String>,
    stop_point_ref: Option<String>,
    arrival_platform_name: Option<String>,
    departure_platform_name: Option<String>,
}

#[derive(Clone, Default)]
pub struct SiriJourney {
    train_numbers: Vec<String>,
    calls: Vec<SiriCall>,
}

pub type JourneysByTrainNumber = HashMap<String, Arc<SiriJourney>>;

pub fn journeys() -> &'static RwLock<Arc<JourneysByTrainNumber>> {
    static JOURNEYS: OnceLock<RwLock<Arc<JourneysByTrainNumber>>> = OnceLock::new();
    JOURNEYS.get_or_init(|| RwLock::new(Arc::new(HashMap::new())))
}

fn trim_zeros(value: &str) -> String {
    if !value.contains('.') {
        return value.to_owned();
    }
    let trimmed = value.trim_end_matches('0');
    if trimmed == "." {
        "0".to_owned()
    } else if let Some(rest) = trimmed.strip_prefix('.') {
        format!("0.{rest}")
    } else if let Some(rest) = trimmed.strip_suffix('.') {
        rest.to_owned()
    } else {
        trimmed.to_owned()
    }
}

pub fn xml_value(raw: &str) -> String {
    let raw = raw.trim();
    if raw.is_empty() {
        return raw.to_owned();
    }
    if raw == "0" {
        return "0".to_owned();
    }
    let hex = raw.trim_start_matches(['-', '+']);
    if let Some(digits) = hex.strip_prefix("0x")
        && !digits.is_empty()
        && digits.bytes().all(|b| b.is_ascii_hexdigit())
    {
        return match i128::from_str_radix(digits, 16) {
            Ok(value) => number_to_string(if raw.starts_with('-') { -(value as f64) } else { value as f64 }),
            Err(_) => raw.to_owned(),
        };
    }
    let number = js_number(raw);
    if !number.is_finite() {
        return raw.to_owned();
    }
    if raw.contains(['e', 'E']) {
        return number_to_string(number);
    }
    let (sign, unsigned) = match raw.as_bytes()[0] {
        b'-' => ("-", &raw[1..]),
        b'+' => ("+", &raw[1..]),
        _ => ("", raw),
    };
    let rest = unsigned.trim_start_matches('0');
    let leading_zeros = unsigned.len() - rest.len();
    if !rest.bytes().all(|b| b.is_ascii_digit() || b == b'.') || rest.matches('.').count() > 1 {
        return raw.to_owned();
    }
    if number == 0.0 {
        return "0".to_owned();
    }
    let parsed = number_to_string(number);
    if parsed.contains(['e', 'E']) {
        return parsed;
    }
    let without_zeros = trim_zeros(rest);
    if raw.contains('.') {
        if parsed == "0" || parsed == without_zeros || parsed == format!("{sign}{without_zeros}") {
            return parsed;
        }
        return raw.to_owned();
    }
    let matches = if leading_zeros > 0 {
        without_zeros == parsed || format!("{sign}{without_zeros}") == parsed
    } else {
        raw == parsed || raw == format!("{sign}{parsed}")
    };
    if matches { parsed } else { raw.to_owned() }
}

fn local_name(name: &str) -> String {
    match name.rfind(':') {
        Some(index) => name[index + 1..].to_owned(),
        None => name.to_owned(),
    }
}

pub fn parse(xml: &str) -> JourneysByTrainNumber {
    let mut reader = Reader::from_str(xml);
    let mut path: Vec<String> = Vec::new();
    let mut text = String::new();
    let mut journey: Option<SiriJourney> = None;
    let mut call: Option<SiriCall> = None;
    let mut journeys: JourneysByTrainNumber = HashMap::new();
    loop {
        match reader.read_event() {
            Ok(Event::Start(start)) => {
                let name = local_name(start.name().as_ref());
                text.clear();
                match name.as_str() {
                    "EstimatedVehicleJourney" if path.ends_with(&["EstimatedJourneyVersionFrame".to_owned()]) => {
                        journey = Some(SiriJourney::default());
                    }
                    "RecordedCall" | "EstimatedCall" if journey.is_some() => call = Some(SiriCall::default()),
                    _ => {}
                }
                path.push(name);
            }
            Ok(Event::Empty(empty)) => {
                let name = local_name(empty.name().as_ref());
                assign(&path, &name, String::new(), &mut journey, &mut call);
            }
            Ok(Event::Text(value)) => {
                text.push_str(&value.xml10_content());
            }
            Ok(Event::GeneralRef(reference)) => {
                let name: &str = reference.as_ref();
                text.push_str(&decode_entity(name));
            }
            Ok(Event::CData(value)) => text.push_str(value.as_ref()),
            Ok(Event::End(_)) => {
                let Some(name) = path.pop() else {
                    continue;
                };
                match name.as_str() {
                    "EstimatedVehicleJourney"
                        if journey.is_some() && !path.iter().any(|n| n == "EstimatedVehicleJourney") =>
                    {
                        let finished = Arc::new(journey.take().unwrap());
                        for train_number in &finished.train_numbers {
                            journeys.insert(train_number.clone(), finished.clone());
                        }
                    }
                    "RecordedCall" | "EstimatedCall" if call.is_some() => {
                        if let (Some(journey), Some(call)) = (journey.as_mut(), call.take()) {
                            journey.calls.push(call);
                        }
                    }
                    _ => {
                        let value = std::mem::take(&mut text);
                        assign(&path, &name, value, &mut journey, &mut call);
                    }
                }
                text.clear();
            }
            Ok(Event::Eof) | Err(_) => break,
            _ => {}
        }
    }
    journeys
}

fn decode_entity(name: &str) -> String {
    if let Some(code) = name.strip_prefix("#x").or_else(|| name.strip_prefix("#X")) {
        return u32::from_str_radix(code, 16).ok().and_then(char::from_u32).map(String::from).unwrap_or_default();
    }
    if let Some(code) = name.strip_prefix('#') {
        return code.parse::<u32>().ok().and_then(char::from_u32).map(String::from).unwrap_or_default();
    }
    match name {
        "amp" => "&",
        "lt" => "<",
        "gt" => ">",
        "quot" => "\"",
        "apos" => "'",
        "nbsp" => "\u{a0}",
        _ => return format!("&{name};"),
    }
    .to_owned()
}

fn assign(path: &[String], name: &str, value: String, journey: &mut Option<SiriJourney>, call: &mut Option<SiriCall>) {
    let parent = path.last().map(String::as_str);
    if let Some(call) = call.as_mut()
        && matches!(parent, Some("RecordedCall" | "EstimatedCall"))
    {
        let value = Some(xml_value(&value));
        match name {
            "Order" => call.order = value,
            "StopPointRef" => call.stop_point_ref = value,
            "ArrivalPlatformName" => call.arrival_platform_name = value,
            "DeparturePlatformName" => call.departure_platform_name = value,
            _ => {}
        }
        return;
    }
    if let Some(journey) = journey.as_mut()
        && name == "TrainNumberRef"
        && parent == Some("TrainNumbers")
    {
        let value = xml_value(&value);
        if !value.is_empty() {
            journey.train_numbers.push(value);
        }
    }
}

pub fn normalize_stop_ref(stop_ref: &str) -> String {
    if let Some(rest) = stop_ref.strip_prefix("FR:ScheduledStopPoint::") {
        return rest.to_owned();
    }
    if let Some(rest) = stop_ref.strip_prefix("SNCF:StopPoint:") {
        return rest.to_owned();
    }
    stop_ref.rsplit(':').next().unwrap_or("").to_owned()
}

pub fn platforms_by_stop_ref(journey: &SiriJourney, prefer_departure: bool) -> HashMap<String, String> {
    let mut calls: Vec<&SiriCall> = journey.calls.iter().collect();
    calls.sort_by(|a, b| {
        let order = |call: &SiriCall| call.order.as_deref().map(js_number).unwrap_or(0.0);
        order(a).partial_cmp(&order(b)).unwrap_or(std::cmp::Ordering::Equal)
    });
    let mut platforms = HashMap::new();
    for call in calls {
        let platform = if prefer_departure {
            call.departure_platform_name.as_ref().or(call.arrival_platform_name.as_ref())
        } else {
            call.arrival_platform_name.as_ref().or(call.departure_platform_name.as_ref())
        };
        let (Some(stop_ref), Some(platform)) = (&call.stop_point_ref, platform) else {
            continue;
        };
        platforms.entry(normalize_stop_ref(stop_ref)).or_insert_with(|| platform.clone());
    }
    platforms
}

pub fn start_polling(href: &'static str, interval: Duration) {
    let Ok(handle) = tokio::runtime::Handle::try_current() else {
        return;
    };
    handle.spawn(async move {
        loop {
            match refresh(href).await {
                Ok(parsed) => *journeys().write().unwrap() = Arc::new(parsed),
                Err(error) => eprintln!("Failed to refresh SNCF SIRI Lite journeys. {error:#}"),
            }
            tokio::time::sleep(interval).await;
        }
    });
}

async fn refresh(href: &str) -> anyhow::Result<JourneysByTrainNumber> {
    let response = crate::http::get(href).timeout(Duration::from_secs(15)).send().await?;
    if !response.status().is_success() {
        anyhow::bail!("Failed to download SNCF SIRI Lite feed (status {}).", response.status().as_u16());
    }
    let content_type =
        response.headers().get("content-type").and_then(|value| value.to_str().ok()).unwrap_or("").to_owned();
    if !content_type.contains("xml") {
        anyhow::bail!("SNCF SIRI Lite feed returned '{content_type}' instead of XML.");
    }
    let text = response.text().await?;
    Ok(tokio::task::spawn_blocking(move || parse(&text)).await?)
}

#[cfg(test)]
mod tests {
    use super::*;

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
}
