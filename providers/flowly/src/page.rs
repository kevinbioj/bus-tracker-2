use std::sync::LazyLock;

use regex::Regex;

use crate::json::js_number;

static VEHICLE_ID: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\( ([A-Za-z0-9_][0-9]+) \)").unwrap());
static LINE_NAME: LazyLock<Regex> = LazyLock::new(|| Regex::new(r#"title="Ligne ([A-Za-z0-9_]+)""#).unwrap());
static LINE_COLORS: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r#"style="background-color:#([A-Za-z0-9_]{6});color:#([A-Za-z0-9_]{6})""#).unwrap());
static DESTINATION: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r#"<i class="far fa-arrow-alt-circle-right mr-1"></i>([^\n\r\u{2028}\u{2029}]+)<"#).unwrap()
});
static BREAK: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"<br[^\n\r\u{2028}\u{2029}]*").unwrap());

#[derive(Debug, PartialEq)]
pub struct Vehicle<'a> {
    pub id: &'a str,
    pub latitude: f64,
    pub longitude: f64,
    pub line: Option<&'a str>,
    pub colors: Option<(String, String)>,
    pub outbound: bool,
    pub destination: Option<String>,
}

fn js_trim(value: &str) -> &str {
    value.trim_matches(|c: char| c.is_whitespace() || c == '\u{feff}')
}

fn js_slice(value: &str, start: isize, end: isize) -> &str {
    let len = value.len() as isize;
    let clamp = |index: isize| if index < 0 { (len + index).max(0) } else { index.min(len) } as usize;
    let (start, end) = (clamp(start), clamp(end));
    if start >= end { "" } else { value.get(start..end).unwrap_or("") }
}

fn index_of(value: &str, pattern: &str) -> isize {
    value.find(pattern).map_or(-1, |index| index as isize)
}

fn position(marker: &str) -> Option<(f64, f64)> {
    let couple = js_slice(marker, index_of(marker, "marker([") + 8, isize::MAX);
    let comma = index_of(couple, ",");
    let latitude = js_number(js_slice(couple, 0, comma));
    let longitude = js_number(js_slice(couple, comma + 1, index_of(couple, "]")));
    if latitude.is_nan() || longitude.is_nan() { None } else { Some((latitude, longitude)) }
}

fn capture<'a>(regex: &Regex, text: &'a str) -> Option<&'a str> {
    regex.captures(text).and_then(|captures| captures.get(1)).map(|group| group.as_str())
}

pub fn parse(page: &str) -> Vec<Vehicle<'_>> {
    let lines: Vec<&str> = page.split('\n').map(|line| js_trim(line.strip_suffix('\r').unwrap_or(line))).collect();
    let markers: Vec<&str> = lines.iter().copied().filter(|line| line.starts_with("vehicles.set")).collect();

    lines
        .iter()
        .copied()
        .filter(|line| line.starts_with("vehicles.get"))
        .filter_map(|popup| {
            let id = capture(&VEHICLE_ID, popup)?;
            let prefix = format!("vehicles.set('{id}',");
            let marker = markers.iter().find(|marker| marker.starts_with(&prefix))?;
            let (latitude, longitude) = position(marker)?;
            Some(Vehicle {
                id,
                latitude,
                longitude,
                line: capture(&LINE_NAME, popup),
                colors: LINE_COLORS
                    .captures(popup)
                    .map(|captures| (captures[1].to_uppercase(), captures[2].to_uppercase())),
                outbound: popup.contains("Aller"),
                destination: capture(&DESTINATION, popup)
                    .map(|destination| BREAK.replace(&destination.replace('\\', ""), "").into_owned()),
            })
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    const PAGE: &str = concat!(
        "<script>\r\n",
        "  vehicles.set('V123', L.marker([-20.8789, 55.4481], { icon: busIcon }));\r\n",
        "  vehicles.get('V123').bindPopup('<b>Véhicule ( V123 )</b><span title=\"Ligne 12\" style=\"background-color:#ff8800;color:#ffffff\">12</span> Aller <i class=\"far fa-arrow-alt-circle-right mr-1\"></i>Gare d\\'Arrivée<br/>Retard: 2 min</div>');\r\n",
        "  vehicles.set('B7', L.marker([abc, 55.1], { icon: busIcon }));\r\n",
        "  vehicles.get('B7').bindPopup('( B7 )');\r\n",
        "  vehicles.get('X9').bindPopup('( X9 ) Retour');\r\n",
        "  vehicles.get('W4').bindPopup('<b>( W4 )</b> Retour');\r\n",
        "  vehicles.set('W4', L.marker([-21.0, 55.2]));\r\n",
        "</script>\r\n",
    );

    #[test]
    fn lit_les_vehicules_de_la_page() {
        assert_eq!(
            parse(PAGE),
            vec![
                Vehicle {
                    id: "V123",
                    latitude: -20.8789,
                    longitude: 55.4481,
                    line: Some("12"),
                    colors: Some(("FF8800".to_owned(), "FFFFFF".to_owned())),
                    outbound: true,
                    destination: Some("Gare d'Arrivée".to_owned()),
                },
                Vehicle {
                    id: "W4",
                    latitude: -21.0,
                    longitude: 55.2,
                    line: None,
                    colors: None,
                    outbound: false,
                    destination: None,
                },
            ]
        );
    }

    #[test]
    fn decoupe_comme_javascript() {
        assert_eq!(js_slice("abc", 0, -1), "ab");
        assert_eq!(js_slice("abc", 7, isize::MAX), "");
        assert_eq!(position("marker([1.5, 2]"), Some((1.5, 2.0)));
        assert_eq!(position("marker([1.5,x]"), None);
    }
}
