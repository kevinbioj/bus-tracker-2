pub fn js_number(value: &str) -> f64 {
    let trimmed = value.trim_matches(|c: char| c.is_whitespace() || c == '\u{feff}');
    if trimmed.is_empty() {
        return 0.0;
    }
    match trimmed {
        "Infinity" | "+Infinity" => return f64::INFINITY,
        "-Infinity" => return f64::NEG_INFINITY,
        _ => {}
    }
    if let Some(hex) = trimmed.strip_prefix("0x").or_else(|| trimmed.strip_prefix("0X")) {
        return u64::from_str_radix(hex, 16).map(|value| value as f64).unwrap_or(f64::NAN);
    }
    if trimmed.bytes().any(|b| b.is_ascii_alphabetic() && b != b'e' && b != b'E') {
        return f64::NAN;
    }
    trimmed.parse::<f64>().unwrap_or(f64::NAN)
}

pub fn to_uint32(value: f64) -> u32 {
    if !value.is_finite() {
        return 0;
    }
    let truncated = value.trunc();
    truncated.rem_euclid(4_294_967_296.0) as u32
}

pub fn js_round(value: f64) -> f64 {
    let floor = value.floor();
    if value - floor >= 0.5 { floor + 1.0 } else { floor }
}

pub fn number_to_string(value: f64) -> String {
    let mut buffer = ryu_js::Buffer::new();
    buffer.format(value).to_owned()
}

pub fn utf16_fnv1a(value: &str) -> u32 {
    let mut hash: u32 = 0x811c9dc5;
    for unit in value.encode_utf16() {
        hash ^= unit as u32;
        hash = hash.wrapping_mul(0x01000193);
    }
    hash
}

pub fn ref_part(value: &str) -> String {
    value.replace(':', "x")
}

pub fn js_slice(value: &str, start: i64, end: Option<i64>) -> &str {
    let len = value.len() as i64;
    let clamp = |index: i64| if index < 0 { (len + index).max(0) } else { index.min(len) };
    let from = clamp(start);
    let to = end.map(clamp).unwrap_or(len);
    if from >= to { "" } else { value.get(from as usize..to as usize).unwrap_or("") }
}

pub fn nth_index_of(input: &str, pattern: &str, n: usize) -> i64 {
    let mut i: i64 = -1;
    for _ in 0..n {
        i += 1;
        match input.get(i.max(0) as usize..).and_then(|rest| rest.find(pattern)) {
            Some(found) => i += found as i64,
            None => return -1,
        }
    }
    i
}

pub fn parse_int(value: &str) -> f64 {
    let trimmed = value.trim_start();
    let (negative, digits) = match trimmed.as_bytes().first() {
        Some(b'-') => (true, &trimmed[1..]),
        Some(b'+') => (false, &trimmed[1..]),
        _ => (false, trimmed),
    };
    let end = digits.bytes().position(|b| !b.is_ascii_digit()).unwrap_or(digits.len());
    if end == 0 {
        return f64::NAN;
    }
    let number: f64 = digits[..end].parse().unwrap_or(f64::NAN);
    if negative { -number } else { number }
}

pub fn locale_compare(a: &str, b: &str) -> std::cmp::Ordering {
    static COLLATOR: std::sync::OnceLock<icu_collator::CollatorBorrowed<'static>> = std::sync::OnceLock::new();
    COLLATOR
        .get_or_init(|| {
            icu_collator::Collator::try_new(Default::default(), icu_collator::options::CollatorOptions::default())
                .expect("root collation data")
        })
        .compare(a, b)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn locale_compare_matches_node_default_collation() {
        let mut values = vec!["a_1", "a-1", "a:1", "A1", "a1", "B", "ab", "a.1", "10", "9", "é", "e", "z"];
        values.sort_by(|a, b| locale_compare(a, b));
        assert_eq!(values.join(" "), "10 9 a_1 a-1 a:1 a.1 a1 A1 ab B e é z");
    }

    #[test]
    fn parse_int_follows_javascript() {
        assert_eq!(parse_int("42abc"), 42.0);
        assert!(parse_int("abc").is_nan());
        assert_eq!(parse_int(" -7"), -7.0);
    }

    #[test]
    fn js_slice_handles_negative_indices() {
        assert_eq!(js_slice("abc:def", 0, Some(-1)), "abc:de");
        assert_eq!(js_slice("abc", 5, None), "");
    }
}
