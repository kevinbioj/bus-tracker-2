#[derive(Clone, PartialEq, prost::Message)]
pub struct FeedMessage {
    #[prost(message, required, tag = "1")]
    pub header: FeedHeader,
    #[prost(message, repeated, tag = "2")]
    pub entity: Vec<FeedEntity>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct FeedHeader {
    #[prost(string, required, tag = "1")]
    pub gtfs_realtime_version: String,
    #[prost(uint64, optional, tag = "3")]
    pub timestamp: Option<u64>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct FeedEntity {
    #[prost(string, required, tag = "1")]
    pub id: String,
    #[prost(bool, optional, tag = "2")]
    pub is_deleted: Option<bool>,
    #[prost(message, optional, tag = "3")]
    pub trip_update: Option<TripUpdate>,
    #[prost(message, optional, tag = "4")]
    pub vehicle: Option<VehiclePosition>,
    #[prost(message, optional, tag = "5")]
    pub alert: Option<Alert>,
    #[prost(message, optional, tag = "6")]
    pub shape: Option<RtShape>,
    #[prost(message, optional, tag = "7")]
    pub stop: Option<RtStop>,
    #[prost(message, optional, tag = "8")]
    pub trip_modifications: Option<TripModifications>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct RtShape {
    #[prost(string, optional, tag = "1")]
    pub shape_id: Option<String>,
    #[prost(string, optional, tag = "2")]
    pub encoded_polyline: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct RtStop {
    #[prost(string, optional, tag = "1")]
    pub stop_id: Option<String>,
    #[prost(message, optional, tag = "3")]
    pub stop_name: Option<TranslatedString>,
    #[prost(float, optional, tag = "6")]
    pub stop_lat: Option<f32>,
    #[prost(float, optional, tag = "7")]
    pub stop_lon: Option<f32>,
    #[prost(string, optional, tag = "11")]
    pub parent_station: Option<String>,
    #[prost(string, optional, tag = "12")]
    pub stop_timezone: Option<String>,
    #[prost(message, optional, tag = "15")]
    pub platform_code: Option<TranslatedString>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct TripModifications {
    #[prost(message, repeated, tag = "1")]
    pub selected_trips: Vec<SelectedTrips>,
    #[prost(string, repeated, tag = "2")]
    pub start_times: Vec<String>,
    #[prost(string, repeated, tag = "3")]
    pub service_dates: Vec<String>,
    #[prost(message, repeated, tag = "4")]
    pub modifications: Vec<Modification>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct SelectedTrips {
    #[prost(string, repeated, tag = "1")]
    pub trip_ids: Vec<String>,
    #[prost(string, optional, tag = "2")]
    pub shape_id: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct Modification {
    #[prost(message, optional, tag = "1")]
    pub start_stop_selector: Option<StopSelector>,
    #[prost(message, optional, tag = "2")]
    pub end_stop_selector: Option<StopSelector>,
    #[prost(int32, optional, tag = "3")]
    pub propagated_modification_delay: Option<i32>,
    #[prost(message, repeated, tag = "4")]
    pub replacement_stops: Vec<ReplacementStop>,
    #[prost(string, optional, tag = "5")]
    pub service_alert_id: Option<String>,
    #[prost(uint64, optional, tag = "6")]
    pub last_modified_time: Option<u64>,
}

#[derive(Clone, PartialEq, Eq, Hash, prost::Message)]
pub struct StopSelector {
    #[prost(uint32, optional, tag = "1")]
    pub stop_sequence: Option<u32>,
    #[prost(string, optional, tag = "2")]
    pub stop_id: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct ReplacementStop {
    #[prost(int32, optional, tag = "1")]
    pub travel_time_to_stop: Option<i32>,
    #[prost(string, optional, tag = "2")]
    pub stop_id: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct ModifiedTripSelector {
    #[prost(string, optional, tag = "1")]
    pub modifications_id: Option<String>,
    #[prost(string, optional, tag = "2")]
    pub affected_trip_id: Option<String>,
    #[prost(string, optional, tag = "3")]
    pub start_time: Option<String>,
    #[prost(string, optional, tag = "4")]
    pub start_date: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct TripUpdate {
    #[prost(message, required, tag = "1")]
    pub trip: TripDescriptor,
    #[prost(message, repeated, tag = "2")]
    pub stop_time_update: Vec<StopTimeUpdate>,
    #[prost(message, optional, tag = "3")]
    pub vehicle: Option<VehicleDescriptor>,
    #[prost(uint64, optional, tag = "4")]
    pub timestamp: Option<u64>,
    #[prost(int32, optional, tag = "5")]
    pub delay: Option<i32>,
    #[prost(message, optional, tag = "6")]
    pub trip_properties: Option<TripProperties>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct StopTimeEvent {
    #[prost(int32, optional, tag = "1")]
    pub delay: Option<i32>,
    #[prost(int64, optional, tag = "2")]
    pub time: Option<i64>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct StopTimeUpdate {
    #[prost(uint32, optional, tag = "1")]
    pub stop_sequence: Option<u32>,
    #[prost(message, optional, tag = "2")]
    pub arrival: Option<StopTimeEvent>,
    #[prost(message, optional, tag = "3")]
    pub departure: Option<StopTimeEvent>,
    #[prost(string, optional, tag = "4")]
    pub stop_id: Option<String>,
    #[prost(int32, optional, tag = "5")]
    pub schedule_relationship: Option<i32>,
    #[prost(message, optional, tag = "6")]
    pub stop_time_properties: Option<StopTimeProperties>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct StopTimeProperties {
    #[prost(string, optional, tag = "1")]
    pub assigned_stop_id: Option<String>,
    #[prost(string, optional, tag = "2")]
    pub stop_headsign: Option<String>,
    #[prost(int32, optional, tag = "3")]
    pub pickup_type: Option<i32>,
    #[prost(int32, optional, tag = "4")]
    pub drop_off_type: Option<i32>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct TripProperties {
    #[prost(string, optional, tag = "1")]
    pub trip_id: Option<String>,
    #[prost(string, optional, tag = "2")]
    pub start_date: Option<String>,
    #[prost(string, optional, tag = "3")]
    pub start_time: Option<String>,
    #[prost(string, optional, tag = "4")]
    pub shape_id: Option<String>,
    #[prost(string, optional, tag = "5")]
    pub trip_headsign: Option<String>,
    #[prost(string, optional, tag = "6")]
    pub trip_short_name: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct VehiclePosition {
    #[prost(message, optional, tag = "1")]
    pub trip: Option<TripDescriptor>,
    #[prost(message, optional, tag = "2")]
    pub position: Option<Position>,
    #[prost(uint32, optional, tag = "3")]
    pub current_stop_sequence: Option<u32>,
    #[prost(int32, optional, tag = "4")]
    pub current_status: Option<i32>,
    #[prost(uint64, optional, tag = "5")]
    pub timestamp: Option<u64>,
    #[prost(int32, optional, tag = "6")]
    pub congestion_level: Option<i32>,
    #[prost(string, optional, tag = "7")]
    pub stop_id: Option<String>,
    #[prost(message, optional, tag = "8")]
    pub vehicle: Option<VehicleDescriptor>,
    #[prost(int32, optional, tag = "9")]
    pub occupancy_status: Option<i32>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct Position {
    #[prost(float, required, tag = "1")]
    pub latitude: f32,
    #[prost(float, required, tag = "2")]
    pub longitude: f32,
    #[prost(float, optional, tag = "3")]
    pub bearing: Option<f32>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct TripDescriptor {
    #[prost(string, optional, tag = "1")]
    pub trip_id: Option<String>,
    #[prost(string, optional, tag = "2")]
    pub start_time: Option<String>,
    #[prost(string, optional, tag = "3")]
    pub start_date: Option<String>,
    #[prost(int32, optional, tag = "4")]
    pub schedule_relationship: Option<i32>,
    #[prost(string, optional, tag = "5")]
    pub route_id: Option<String>,
    #[prost(uint32, optional, tag = "6")]
    pub direction_id: Option<u32>,
    #[prost(message, optional, tag = "7")]
    pub modified_trip: Option<ModifiedTripSelector>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct VehicleDescriptor {
    #[prost(string, optional, tag = "1")]
    pub id: Option<String>,
    #[prost(string, optional, tag = "2")]
    pub label: Option<String>,
    #[prost(string, optional, tag = "3")]
    pub license_plate: Option<String>,
    #[prost(int32, optional, tag = "4")]
    pub wheelchair_accessible: Option<i32>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct TimeRange {
    #[prost(uint64, optional, tag = "1")]
    pub start: Option<u64>,
    #[prost(uint64, optional, tag = "2")]
    pub end: Option<u64>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct EntitySelector {
    #[prost(string, optional, tag = "1")]
    pub agency_id: Option<String>,
    #[prost(string, optional, tag = "2")]
    pub route_id: Option<String>,
    #[prost(int32, optional, tag = "3")]
    pub route_type: Option<i32>,
    #[prost(message, optional, tag = "4")]
    pub trip: Option<TripDescriptor>,
    #[prost(string, optional, tag = "5")]
    pub stop_id: Option<String>,
    #[prost(uint32, optional, tag = "6")]
    pub direction_id: Option<u32>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct Translation {
    #[prost(string, required, tag = "1")]
    pub text: String,
    #[prost(string, optional, tag = "2")]
    pub language: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct TranslatedString {
    #[prost(message, repeated, tag = "1")]
    pub translation: Vec<Translation>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct LocalizedImage {
    #[prost(string, required, tag = "1")]
    pub url: String,
    #[prost(string, required, tag = "2")]
    pub media_type: String,
    #[prost(string, optional, tag = "3")]
    pub language: Option<String>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct TranslatedImage {
    #[prost(message, repeated, tag = "1")]
    pub localized_image: Vec<LocalizedImage>,
}

#[derive(Clone, PartialEq, prost::Message)]
pub struct Alert {
    #[prost(message, repeated, tag = "1")]
    pub active_period: Vec<TimeRange>,
    #[prost(message, repeated, tag = "5")]
    pub informed_entity: Vec<EntitySelector>,
    #[prost(int32, optional, tag = "6")]
    pub cause: Option<i32>,
    #[prost(int32, optional, tag = "7")]
    pub effect: Option<i32>,
    #[prost(message, optional, tag = "8")]
    pub url: Option<TranslatedString>,
    #[prost(message, optional, tag = "10")]
    pub header_text: Option<TranslatedString>,
    #[prost(message, optional, tag = "11")]
    pub description_text: Option<TranslatedString>,
    #[prost(int32, optional, tag = "14")]
    pub severity_level: Option<i32>,
    #[prost(message, optional, tag = "15")]
    pub image: Option<TranslatedImage>,
    #[prost(message, optional, tag = "16")]
    pub image_alternative_text: Option<TranslatedString>,
    #[prost(message, repeated, tag = "2")]
    pub communication_period: Vec<TimeRange>,
    #[prost(message, repeated, tag = "3")]
    pub impact_period: Vec<TimeRange>,
}

pub mod schedule_relationship {
    pub const ADDED: i32 = 1;
    pub const CANCELED: i32 = 3;
    pub const DELETED: i32 = 7;
    pub const NEW: i32 = 8;
}

pub mod stop_relationship {
    pub const SKIPPED: i32 = 1;
    pub const NO_DATA: i32 = 2;
}

pub const STOPPED_AT: i32 = 1;

impl TripDescriptor {
    pub fn is_canceled(&self) -> bool {
        matches!(self.schedule_relationship, Some(schedule_relationship::CANCELED | schedule_relationship::DELETED))
    }

    pub fn is_added(&self) -> bool {
        matches!(self.schedule_relationship, Some(schedule_relationship::ADDED | schedule_relationship::NEW))
    }
}

pub fn wheelchair_override(descriptors: &[Option<&VehicleDescriptor>]) -> Option<Option<bool>> {
    for descriptor in descriptors.iter().flatten() {
        match descriptor.wheelchair_accessible {
            Some(1) => return Some(None),
            Some(2) => return Some(Some(true)),
            Some(3) => return Some(Some(false)),
            _ => {}
        }
    }
    None
}

pub fn occupancy(status: Option<i32>) -> Option<&'static str> {
    match status? {
        0 | 1 => Some("LOW"),
        2 | 3 => Some("MEDIUM"),
        4 | 5 => Some("HIGH"),
        6 | 8 => Some("NO_PASSENGERS"),
        _ => None,
    }
}
