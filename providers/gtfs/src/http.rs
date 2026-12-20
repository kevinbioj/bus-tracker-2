use std::io::Write;
use std::path::Path;
use std::sync::OnceLock;
use std::time::Duration;

use anyhow::{Result, bail};
use base64::Engine;
use futures_util::StreamExt;
use sha2::Digest;

const TIMEOUT: Duration = Duration::from_secs(30);

#[derive(Clone)]
pub enum Auth {
    Basic { username: Option<String>, password: Option<String> },
}

impl Auth {
    pub fn headers(&self) -> Vec<(String, String)> {
        match self {
            Auth::Basic { username, password } => {
                let credentials =
                    format!("{}:{}", username.as_deref().unwrap_or(""), password.as_deref().unwrap_or(""));
                vec![(
                    "Authorization".to_owned(),
                    format!("Basic {}", base64::engine::general_purpose::STANDARD.encode(credentials)),
                )]
            }
        }
    }
}

fn user_agent() -> String {
    let platform = match std::env::consts::OS {
        "macos" => "darwin",
        "windows" => "win32",
        other => other,
    };
    let arch = match std::env::consts::ARCH {
        "x86_64" => "x64",
        "aarch64" => "arm64",
        other => other,
    };
    format!("Bus-Tracker.fr-GTFS/1.0 ({platform} {arch}) fetch")
}

fn fetched_url(href: &str) -> String {
    static MIRROR: OnceLock<Option<String>> = OnceLock::new();
    match MIRROR.get_or_init(|| std::env::var("BT_HREF_MIRROR").ok().filter(|mirror| !mirror.is_empty())) {
        Some(mirror) => {
            format!("{mirror}{}", url::form_urlencoded::byte_serialize(href.as_bytes()).collect::<String>())
        }
        None => href.to_owned(),
    }
}

fn client() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| reqwest::Client::builder().user_agent(user_agent()).build().expect("http client"))
}

#[derive(Clone, Default, PartialEq, Eq)]
pub struct Freshness {
    pub last_modified: Option<String>,
    pub etag: Option<String>,
}

fn normalize_etag(etag: &str) -> String {
    let etag = etag.strip_prefix("W/").unwrap_or(etag);
    for suffix in ["-gzip\"", "-br\"", "-deflate\"", "-zstd\""] {
        if let Some(stripped) = etag.strip_suffix(suffix) {
            return format!("{stripped}\"");
        }
    }
    etag.to_owned()
}

fn read_freshness(headers: &reqwest::header::HeaderMap) -> Freshness {
    let header = |name: &str| headers.get(name).and_then(|value| value.to_str().ok()).map(str::to_owned);
    Freshness { last_modified: header("last-modified"), etag: header("etag").map(|etag| normalize_etag(&etag)) }
}

pub fn get(href: &str) -> reqwest::RequestBuilder {
    request(reqwest::Method::GET, href, None)
}

fn request(method: reqwest::Method, href: &str, auth: Option<&Auth>) -> reqwest::RequestBuilder {
    with_auth(client().request(method, fetched_url(href)), auth)
}

fn with_auth(request: reqwest::RequestBuilder, auth: Option<&Auth>) -> reqwest::RequestBuilder {
    let mut request = request;
    for (name, value) in auth.map(|auth| auth.headers()).unwrap_or_default() {
        request = request.header(name, value);
    }
    request
}

pub async fn fetch_freshness(href: &str, auth: Option<&Auth>, method: reqwest::Method) -> Result<Freshness> {
    let response = request(method, href, auth).timeout(TIMEOUT).send().await?;
    if !response.status().is_success() {
        bail!("Unable to get response from '{href}' (status {}).", response.status().as_u16());
    }
    Ok(read_freshness(response.headers()))
}

pub struct Download {
    pub freshness: Freshness,
    pub hash: String,
}

pub async fn download(href: &str, auth: Option<&Auth>, path: &Path) -> Result<Download> {
    let response = request(reqwest::Method::GET, href, auth).timeout(TIMEOUT).send().await?;
    if !response.status().is_success() {
        bail!("Download from '{href}' failed ({}).", response.status().as_u16());
    }
    let freshness = read_freshness(response.headers());
    let mut file = std::fs::File::create(path)?;
    let mut hasher = sha2::Sha256::new();
    let mut stream = response.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk?;
        hasher.update(&chunk);
        file.write_all(&chunk)?;
    }
    file.flush()?;
    Ok(Download { freshness, hash: base64::engine::general_purpose::STANDARD.encode(hasher.finalize()) })
}
