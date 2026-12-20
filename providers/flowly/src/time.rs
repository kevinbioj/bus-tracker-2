use jiff::fmt::temporal::DateTimePrinter;
use jiff::tz::TimeZone;
use jiff::{Timestamp, ZonedDateTime};

pub const ZONE: &str = "Europe/Paris";

pub fn zone() -> TimeZone {
    TimeZone::get(ZONE).expect("Europe/Paris time zone")
}

pub fn zoned_string(zoned: &ZonedDateTime) -> String {
    DateTimePrinter::new().timestamp_with_offset_to_string(&zoned.timestamp(), zoned.offset())
}

pub fn instant_string(timestamp: Timestamp) -> String {
    timestamp.to_string()
}
