use std::collections::HashMap;
use std::sync::Arc;

use crate::static_gtfs::stop_time_store::StopTimeStore;

#[derive(Default)]
pub struct StopIndex {
    pub area_slots: HashMap<Arc<str>, u32>,
    pub area_start: Vec<u32>,
    pub area_count: Vec<u32>,
    pub stop_time_idx: Vec<u32>,
}

impl StopIndex {
    pub fn range_of(&self, area_id: &str) -> Option<(usize, usize)> {
        let slot = *self.area_slots.get(area_id)? as usize;
        let start = self.area_start[slot] as usize;
        Some((start, start + self.area_count[slot] as usize))
    }

    pub fn stop_time_at(&self, position: usize) -> u32 {
        self.stop_time_idx[position]
    }
}

pub fn build_stop_index(
    store: &StopTimeStore,
    valid_trips: impl Iterator<Item = u32>,
    area_of_stop: &[Option<Arc<str>>],
) -> StopIndex {
    const NO_TRIP: u32 = u32::MAX;
    let mut trip_of_stop_time = vec![NO_TRIP; store.size()];
    for trip in valid_trips {
        let start = store.trip_start[trip as usize] as usize;
        let end = start + store.trip_count[trip as usize] as usize;
        for slot in &mut trip_of_stop_time[start..end] {
            *slot = trip;
        }
    }

    const UNRESOLVED: i64 = -2;
    const NO_AREA: i64 = -1;
    let mut area_slots: HashMap<Arc<str>, u32> = HashMap::new();
    let mut counts: Vec<u32> = Vec::new();
    let mut slot_of_stop = vec![UNRESOLVED; area_of_stop.len()];
    let mut slot_of_stop_time = vec![NO_AREA as i32; store.size()];

    for index in 0..store.size() {
        let trip = trip_of_stop_time[index];
        if trip == NO_TRIP {
            continue;
        }
        let stop = store.stop_index(index as u32, trip) as usize;
        let mut slot = slot_of_stop[stop];
        if slot == UNRESOLVED {
            slot = match &area_of_stop[stop] {
                None => NO_AREA,
                Some(area_id) => match area_slots.get(area_id) {
                    Some(&slot) => slot as i64,
                    None => {
                        let slot = counts.len() as u32;
                        area_slots.insert(area_id.clone(), slot);
                        counts.push(0);
                        slot as i64
                    }
                },
            };
            slot_of_stop[stop] = slot;
        }
        if slot == NO_AREA {
            continue;
        }
        slot_of_stop_time[index] = slot as i32;
        counts[slot as usize] += 1;
    }

    let mut area_start = Vec::with_capacity(counts.len());
    let mut offset = 0u32;
    for &count in &counts {
        area_start.push(offset);
        offset += count;
    }

    let mut stop_time_idx = vec![0u32; offset as usize];
    let mut write_cursor = area_start.clone();
    for (index, &slot) in slot_of_stop_time.iter().enumerate() {
        if slot < 0 {
            continue;
        }
        let cursor = write_cursor[slot as usize];
        stop_time_idx[cursor as usize] = index as u32;
        write_cursor[slot as usize] = cursor + 1;
    }

    for slot in 0..counts.len() {
        let start = area_start[slot] as usize;
        let count = counts[slot] as usize;
        if count < 2 {
            continue;
        }
        stop_time_idx[start..start + count].sort_by_key(|&stop_time| store.departure_secs[stop_time as usize]);
    }

    StopIndex { area_slots, area_start, area_count: counts, stop_time_idx }
}
