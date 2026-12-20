pub mod added_trips;
pub mod compute;
pub mod journey;
pub mod paths;
pub mod positions;
pub mod published;
pub mod restore_shape;
pub mod trip_modification;

use crate::util::date::Day;

pub const TERMINUS_GRACE_MS: i64 = 120_000;

#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct JourneyKey {
    pub date: Day,
    pub trip: u32,
}
