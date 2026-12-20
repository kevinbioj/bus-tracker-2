use std::sync::LazyLock;

use regex::Regex;

static STATUS: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"(?i)\[<span[^>]*>([^<]+)</span>\]").unwrap());
static LINE: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)(?:\{Route\}:|Ligne:)(?:\s*</?[^>]+>)*\s*(?:<[^>]+>)?((?-i:[0-9A-Za-z_-])+)(?:</[^>]+>)?").unwrap()
});
static DESTINATION: LazyLock<Regex> =
    LazyLock::new(|| Regex::new(r"(?i)(?:\{RunDestination\}:|Destination:)\s*([^<\n]+)").unwrap());
static LAST_LOC: LazyLock<Regex> = LazyLock::new(|| {
    Regex::new(r"(?i)(?:\{LastLoc\}:|Dernière position:)\s*([0-9]{2}/[0-9]{2}/[0-9]{4} [0-9]{2}:[0-9]{2}:[0-9]{2})")
        .unwrap()
});

const OFF_MARKERS: &[&str] = &["Eteint", "SwitchedOff"];
const DEADHEAD_STATUSES: &[&str] = &["En haut le pied"];

#[derive(Debug, PartialEq)]
pub enum PopUp<'a> {
    Off,
    OutOfService { status: Option<&'a str> },
    Unreadable { status: Option<&'a str> },
    InService { line: &'a str, destination: Option<&'a str>, last_position_at: &'a str },
}

fn js_trim(value: &str) -> &str {
    value.trim_matches(|c: char| c.is_whitespace() || c == '\u{feff}')
}

fn capture<'a>(regex: &Regex, text: &'a str) -> Option<&'a str> {
    regex.captures(text).and_then(|captures| captures.get(1)).map(|group| group.as_str())
}

pub fn parse(text: &str) -> PopUp<'_> {
    if OFF_MARKERS.iter().any(|marker| text.contains(marker)) {
        return PopUp::Off;
    }

    let status = capture(&STATUS, text).map(js_trim);
    let line = capture(&LINE, text);
    let Some(line) = line.filter(|_| !status.is_some_and(|status| DEADHEAD_STATUSES.contains(&status))) else {
        return PopUp::OutOfService { status };
    };

    let Some(last_position_at) = capture(&LAST_LOC, text) else {
        return PopUp::Unreadable { status };
    };

    let destination = capture(&DESTINATION, text).map(js_trim).filter(|destination| !destination.is_empty());
    PopUp::InService { line, destination, last_position_at }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn header(status: &str) -> String {
        format!(
            r#"<p style="line-height: 1.3em; margin: 1px; font-weight: bold;"><a href='vehicleInfo.aspx?vehicleId=27' target='_blank' class='map'>Véhicule 27</a><br>[<span style="color: #FF8A52;">{status}</span>]</p><p style="line-height: 1.3em; margin: 1px;">"#
        )
    }

    fn service(line: &str) -> String {
        format!(
            r#"<br>Agent: X<br>Ligne: <span style="font-weight: bold; color: #2FA9E1;">{line}</span><br>Service véhicule: {line} - 4<br>Service agent: <a target='_blank' rel='noopener noreferrer' style='text-decoration: none; color: inherit;' href='timetable.aspx?timetableType=Duties&ddu_name=2105'>2105</a>"#
        )
    }

    #[test]
    fn lit_un_vehicule_en_service() {
        let text = format!(
            "{}{}<br>Destination: Hôpital via Verdun (101)<br>Prochain arrêt: Verdun<br>Dernière position: 11/12/2026 18:05:35</p>",
            header("En route"),
            service("T1")
        );
        assert_eq!(
            parse(&text),
            PopUp::InService {
                line: "T1",
                destination: Some("Hôpital via Verdun (101)"),
                last_position_at: "11/12/2026 18:05:35"
            }
        );
    }

    #[test]
    fn garde_un_vehicule_en_service_sans_destination() {
        let text = format!(
            "{}{}<br>Prochain arrêt: Verdun<br>Dernière position: 11/12/2026 20:14:34</p>",
            header("En route, pas sur le trajet"),
            service("T5")
        );
        assert_eq!(
            parse(&text),
            PopUp::InService { line: "T5", destination: None, last_position_at: "11/12/2026 20:14:34" }
        );
    }

    #[test]
    fn ecarte_un_vehicule_sans_ligne() {
        let text = format!("{}<br>Dernière position: 11/12/2026 14:46:13</p>", header("Défaut radio"));
        assert_eq!(parse(&text), PopUp::OutOfService { status: Some("Défaut radio") });
    }

    #[test]
    fn ecarte_un_vehicule_haut_le_pied() {
        let text = format!(
            "{}{}<br>Prochain arrêt: Dépôt<br>Dernière position: 11/12/2026 19:02:11</p>",
            header("En haut le pied"),
            service("TL")
        );
        assert_eq!(parse(&text), PopUp::OutOfService { status: Some("En haut le pied") });
    }

    #[test]
    fn reconnait_un_vehicule_eteint() {
        let text = format!("{}<br>Dernière position: 11/12/2026 08:00:31</p>", header("Eteint"));
        assert_eq!(parse(&text), PopUp::Off);
    }

    #[test]
    fn signale_une_derniere_position_illisible() {
        let text = format!("{}{}</p>", header("En route"), service("T1"));
        assert_eq!(parse(&text), PopUp::Unreadable { status: Some("En route") });
    }

    #[test]
    fn lit_le_format_a_etiquettes() {
        let text = "{Route}: <b>12</b><br>{RunDestination}: Gare<br>{LastLoc}: 11/12/2026 10:00:00";
        assert_eq!(
            parse(text),
            PopUp::InService { line: "12", destination: Some("Gare"), last_position_at: "11/12/2026 10:00:00" }
        );
    }
}
