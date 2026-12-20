use crate::util::js::js_round;

fn encode_signed_number(value: i64, out: &mut String) {
    let mut current = if value < 0 { -2 * value - 1 } else { 2 * value };
    while current >= 0x20 {
        out.push(char::from_u32(((0x20 | (current % 0x20)) + 63) as u32).unwrap());
        current /= 0x20;
    }
    out.push(char::from_u32((current + 63) as u32).unwrap());
}

pub fn encode_points(points: &[(f64, f64)], factor: f64) -> String {
    let mut out = String::with_capacity(points.len() * 6);
    let mut previous_lat = 0i64;
    let mut previous_lon = 0i64;
    for &(lat, lon) in points {
        let current_lat = js_round(lat * factor) as i64;
        let current_lon = js_round(lon * factor) as i64;
        encode_signed_number(current_lat - previous_lat, &mut out);
        encode_signed_number(current_lon - previous_lon, &mut out);
        previous_lat = current_lat;
        previous_lon = current_lon;
    }
    out
}

pub const LINE_PATH_FACTOR: f64 = 1_000_000.0;

fn read_signed(bytes: &[u16], index: &mut usize) -> Option<f64> {
    let mut result = 0f64;
    let mut multiplier = 1f64;
    loop {
        let byte = (*bytes.get(*index)? as i64) - 63;
        *index += 1;
        result += (byte & 0x1f) as f64 * multiplier;
        multiplier *= 32.0;
        if byte < 0x20 {
            break;
        }
    }
    Some(if result % 2.0 == 1.0 { -(result + 1.0) / 2.0 } else { result / 2.0 })
}

pub fn decode_polyline(encoded: &str, factor: f64) -> Vec<(f64, f64)> {
    let bytes: Vec<u16> = encoded.encode_utf16().collect();
    let mut index = 0usize;
    let mut points = Vec::new();
    let (mut lat, mut lon) = (0f64, 0f64);
    while index < bytes.len() {
        let (Some(delta_lat), Some(delta_lon)) = (read_signed(&bytes, &mut index), read_signed(&bytes, &mut index))
        else {
            return Vec::new();
        };
        lat += delta_lat;
        lon += delta_lon;
        points.push((lat / factor, lon / factor));
    }
    points
}
