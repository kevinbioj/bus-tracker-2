use std::collections::HashMap;
use std::sync::Arc;

pub const NO_PICKUP: u8 = 1;
pub const NO_DROP_OFF: u8 = 2;
pub const PHONE_PICKUP: u8 = 4;
pub const DRIVER_PICKUP: u8 = 8;

pub const MAX_PATTERN_CANDIDATES: usize = 8;

pub struct StopTimeColumns {
    pub stop_idx: Vec<u32>,
    pub sequence: Vec<u32>,
    pub flags: Vec<u8>,
    pub distance: Vec<f32>,
    pub headsign_idx: Option<Vec<u32>>,
}

#[derive(Default)]
pub struct StopTimeStore {
    pub arrival_secs: Vec<u32>,
    pub departure_secs: Vec<u32>,
    pub trip_start: Vec<u32>,
    pub trip_count: Vec<u32>,
    pub trip_first_arrival_secs: Vec<u32>,
    pub trip_last_arrival_secs: Vec<u32>,
    pub trip_last_departure_secs: Vec<u32>,
    pub headsign_list: Vec<Arc<str>>,
    pub trip_pattern: Vec<u32>,
    pub pattern_start: Vec<u32>,
    pub pattern_stop_idx: Vec<u32>,
    pub pattern_sequence: Vec<u32>,
    pub pattern_flags: Vec<u8>,
    pub pattern_distance: Vec<f32>,
    pub pattern_headsign_idx: Option<Vec<u32>>,
    pub trip_order: Vec<u32>,
}

impl StopTimeStore {
    pub fn set_stop_time_columns(&mut self, columns: StopTimeColumns) {
        let same_slice = |a: usize, b: usize, count: usize| {
            for i in 0..count {
                if columns.stop_idx[a + i] != columns.stop_idx[b + i]
                    || columns.sequence[a + i] != columns.sequence[b + i]
                    || columns.flags[a + i] != columns.flags[b + i]
                    || columns.distance[a + i].to_bits() != columns.distance[b + i].to_bits()
                {
                    return false;
                }
                if let Some(headsigns) = &columns.headsign_idx
                    && headsigns[a + i] != headsigns[b + i]
                {
                    return false;
                }
            }
            true
        };

        let hash_slice = |start: usize, count: usize| {
            let mut hash: u32 = 0x811c9dc5 ^ count as u32;
            let mut mix = |value: u32| hash = (hash ^ value).wrapping_mul(0x01000193);
            for i in start..start + count {
                mix(columns.stop_idx[i]);
                mix(columns.sequence[i]);
                mix(columns.flags[i] as u32);
                mix(columns.distance[i].to_bits());
                if let Some(headsigns) = &columns.headsign_idx {
                    mix(headsigns[i]);
                }
            }
            hash
        };

        let trip_total = self.trip_start.len();
        let mut trip_pattern = vec![0u32; trip_total];
        let mut patterns_by_hash: HashMap<u32, Vec<u32>> = HashMap::new();
        let mut representative_starts: Vec<u32> = Vec::new();
        let mut pattern_counts: Vec<u32> = Vec::new();
        let mut served_trips: Vec<u32> = Vec::new();

        for trip in 0..trip_total {
            let count = self.trip_count[trip];
            if count == 0 {
                continue;
            }
            served_trips.push(trip as u32);
            let start = self.trip_start[trip];
            let hash = hash_slice(start as usize, count as usize);
            let candidates = patterns_by_hash.entry(hash).or_default();
            let found = candidates.iter().copied().find(|&candidate| {
                pattern_counts[candidate as usize] == count
                    && same_slice(representative_starts[candidate as usize] as usize, start as usize, count as usize)
            });
            let pattern = match found {
                Some(pattern) => pattern,
                None => {
                    let pattern = representative_starts.len() as u32;
                    representative_starts.push(start);
                    pattern_counts.push(count);
                    if candidates.len() < MAX_PATTERN_CANDIDATES {
                        candidates.push(pattern);
                    }
                    pattern
                }
            };
            trip_pattern[trip] = pattern;
        }

        let mut pattern_start = Vec::with_capacity(representative_starts.len());
        let mut total_length = 0u32;
        for count in &pattern_counts {
            pattern_start.push(total_length);
            total_length += count;
        }

        let total = total_length as usize;
        let mut pattern_stop_idx = Vec::with_capacity(total);
        let mut pattern_sequence = Vec::with_capacity(total);
        let mut pattern_flags = Vec::with_capacity(total);
        let mut pattern_distance = Vec::with_capacity(total);
        let mut pattern_headsign_idx = columns.headsign_idx.as_ref().map(|_| Vec::with_capacity(total));

        for (pattern, &from) in representative_starts.iter().enumerate() {
            let from = from as usize;
            let to = from + pattern_counts[pattern] as usize;
            pattern_stop_idx.extend_from_slice(&columns.stop_idx[from..to]);
            pattern_sequence.extend_from_slice(&columns.sequence[from..to]);
            pattern_flags.extend_from_slice(&columns.flags[from..to]);
            pattern_distance.extend_from_slice(&columns.distance[from..to]);
            if let (Some(target), Some(source)) = (&mut pattern_headsign_idx, &columns.headsign_idx) {
                target.extend_from_slice(&source[from..to]);
            }
        }

        served_trips.sort_by_key(|&trip| self.trip_start[trip as usize]);

        self.trip_pattern = trip_pattern;
        self.pattern_start = pattern_start;
        self.pattern_stop_idx = pattern_stop_idx;
        self.pattern_sequence = pattern_sequence;
        self.pattern_flags = pattern_flags;
        self.pattern_distance = pattern_distance;
        self.pattern_headsign_idx = pattern_headsign_idx;
        self.trip_order = served_trips;
    }

    pub fn size(&self) -> usize {
        self.arrival_secs.len()
    }

    pub fn trip_of(&self, stop_time_idx: u32) -> u32 {
        let mut low = 0usize;
        let mut high = self.trip_order.len().saturating_sub(1);
        while low < high {
            let middle = (low + high).div_ceil(2);
            if self.trip_start[self.trip_order[middle] as usize] <= stop_time_idx {
                low = middle;
            } else {
                high = middle - 1;
            }
        }
        self.trip_order[low]
    }

    pub fn position_of(&self, stop_time_idx: u32, trip_idx: u32) -> usize {
        (self.pattern_start[self.trip_pattern[trip_idx as usize] as usize] + stop_time_idx
            - self.trip_start[trip_idx as usize]) as usize
    }

    pub fn stop_index(&self, stop_time_idx: u32, trip_idx: u32) -> u32 {
        self.pattern_stop_idx[self.position_of(stop_time_idx, trip_idx)]
    }

    pub fn stop_headsign(&self, stop_time_idx: u32, trip_idx: u32) -> Option<&Arc<str>> {
        let headsigns = self.pattern_headsign_idx.as_ref()?;
        let index = headsigns[self.position_of(stop_time_idx, trip_idx)];
        if index == 0 { None } else { self.headsign_list.get(index as usize) }
    }

    pub fn flags(&self, stop_time_idx: u32, trip_idx: u32) -> u8 {
        self.pattern_flags[self.position_of(stop_time_idx, trip_idx)]
    }

    pub fn sequence(&self, stop_time_idx: u32, trip_idx: u32) -> u32 {
        self.pattern_sequence[self.position_of(stop_time_idx, trip_idx)]
    }

    pub fn served_stops(&self, stop_count: usize) -> Vec<u32> {
        let mut served = vec![false; stop_count];
        for &index in &self.pattern_stop_idx {
            served[index as usize] = true;
        }
        (0..stop_count as u32).filter(|&index| served[index as usize]).collect()
    }
}

pub fn flags_to_strings(bitmask: u8) -> Vec<&'static str> {
    let mut flags = Vec::new();
    if bitmask & NO_PICKUP != 0 {
        flags.push("NO_PICKUP");
    }
    if bitmask & NO_DROP_OFF != 0 {
        flags.push("NO_DROP_OFF");
    }
    if bitmask & PHONE_PICKUP != 0 {
        flags.push("PHONE_PICKUP");
    }
    if bitmask & DRIVER_PICKUP != 0 {
        flags.push("DRIVER_PICKUP");
    }
    flags
}

pub fn call_on_demand(bitmask: u8) -> Option<&'static str> {
    if bitmask & PHONE_PICKUP != 0 {
        return Some("PHONE");
    }
    if bitmask & DRIVER_PICKUP != 0 {
        return Some("DRIVER");
    }
    None
}
