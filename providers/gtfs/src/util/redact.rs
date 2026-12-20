use regex::Regex;
use std::sync::OnceLock;

const MIN_SECRET_LENGTH: usize = 8;
const REDACTED: &str = "***";

fn sensitive_query_param() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)^(api[-_]?key|key|token|secret|password|pass|auth|signature)$").unwrap())
}

fn sensitive_env_name() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)KEY|TOKEN|SECRET|PASSWORD|PASS|AUTH|SIGNATURE").unwrap())
}

fn identity_env_name() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?i)USER|LOGIN|NAME|HOST|URL|PORT|MAIL").unwrap())
}

fn collect_secrets() -> Vec<String> {
    std::env::vars()
        .filter(|(name, value)| {
            value.chars().count() >= MIN_SECRET_LENGTH
                && sensitive_env_name().is_match(name)
                && !identity_env_name().is_match(name)
        })
        .map(|(_, value)| value)
        .collect()
}

fn redact_secrets(text: &str, secrets: &[String]) -> (String, bool) {
    let mut redacted = false;
    let mut result = text.to_owned();
    for secret in secrets {
        if result.contains(secret.as_str()) {
            redacted = true;
            result = result.replace(secret.as_str(), REDACTED);
        }
    }
    (result, redacted)
}

pub struct RedactedHref {
    pub href: String,
    pub redacted: bool,
}

pub fn redact_href(href: &str) -> RedactedHref {
    let secrets = collect_secrets();
    let Ok(mut url) = url::Url::parse(href) else {
        let (text, redacted) = redact_secrets(href, &secrets);
        return RedactedHref { href: text, redacted };
    };

    let mut redacted = false;
    if !url.username().is_empty() || url.password().is_some() {
        let _ = url.set_username("");
        let _ = url.set_password(None);
        redacted = true;
    }

    let pairs: Vec<(String, String)> = url.query_pairs().into_owned().collect();
    if pairs.iter().any(|(name, _)| sensitive_query_param().is_match(name)) {
        let mut seen = std::collections::HashSet::new();
        let mut rewritten: Vec<(String, String)> = Vec::new();
        for (name, value) in &pairs {
            if sensitive_query_param().is_match(name) {
                if seen.insert(name.clone()) {
                    if !value.is_empty() {
                        redacted = true;
                    }
                    rewritten.push((name.clone(), REDACTED.to_owned()));
                }
            } else {
                rewritten.push((name.clone(), value.clone()));
            }
        }
        url.query_pairs_mut().clear().extend_pairs(rewritten);
    }

    let mut tail = url.path().to_owned();
    if let Some(query) = url.query()
        && !query.is_empty()
    {
        tail.push('?');
        tail.push_str(query);
    }
    if let Some(fragment) = url.fragment()
        && !fragment.is_empty()
    {
        tail.push('#');
        tail.push_str(fragment);
    }
    let (path, path_redacted) = redact_secrets(&tail, &secrets);
    let host = match url.port() {
        Some(port) => format!("{}:{port}", url.host_str().unwrap_or_default()),
        None => url.host_str().unwrap_or_default().to_owned(),
    };

    RedactedHref { href: format!("{}://{host}{path}", url.scheme()), redacted: redacted || path_redacted }
}
