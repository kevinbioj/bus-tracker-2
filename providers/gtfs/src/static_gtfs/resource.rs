use std::io::{Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::time::Duration;

use anyhow::Result;

use crate::config::{SourceOptions, StaleCheck};
use crate::http::{Freshness, fetch_freshness};
use crate::util::date::Day;
use crate::util::log::Logger;
use crate::util::time::now_ms;

const RECHECK_MS: i64 = 60 * 60 * 1000;
const LISTING_TIMEOUT: Duration = Duration::from_secs(30);
const SERVICE_WINDOW_DAYS: i32 = 7;

pub fn service_window(today: Day) -> (Day, Day) {
    (today.add(-1), today.add(SERVICE_WINDOW_DAYS))
}

pub fn window_ended(window: (Day, Day), today: Day) -> bool {
    window.1 < today.add(SERVICE_WINDOW_DAYS)
}

pub struct Archive {
    directory: PathBuf,
    pub path: PathBuf,
    pub resource: LoadedResource,
}

impl Archive {
    pub async fn download(id: &str, options: &SourceOptions) -> Result<Archive> {
        let directory = tempfile_dir(id)?;
        let path = directory.join("resource.zip");
        let mut archive = Archive { directory, path, resource: LoadedResource::default() };
        let version = published_version(options).await.ok().flatten();
        let download = crate::http::download(&options.static_href, options.static_auth.as_ref(), &archive.path).await?;
        archive.resource =
            LoadedResource { freshness: download.freshness, hash: download.hash, version, checked_at_ms: now_ms() };
        Ok(archive)
    }
}

impl Drop for Archive {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.directory);
    }
}

#[derive(Clone, Default)]
pub struct LoadedResource {
    pub freshness: Freshness,
    pub hash: String,
    pub version: Option<String>,
    pub checked_at_ms: i64,
}

fn parse_http_date(value: Option<&str>) -> Option<i64> {
    let value = value?;
    jiff::fmt::rfc2822::parse(value)
        .map(|zoned| zoned.timestamp().as_millisecond())
        .ok()
        .or_else(|| value.parse::<jiff::Timestamp>().ok().map(|timestamp| timestamp.as_millisecond()))
}

fn same_instant(a: Option<i64>, b: Option<i64>) -> bool {
    matches!((a, b), (Some(a), Some(b)) if a == b)
}

pub async fn is_stale(options: &SourceOptions, resource: &LoadedResource, log: &Logger) -> bool {
    let expired = || now_ms() - resource.checked_at_ms >= RECHECK_MS;
    let result = match options.stale_check {
        StaleCheck::Freshness => {
            if resource.freshness.last_modified.is_none() && resource.freshness.etag.is_none() {
                return expired();
            }
            is_stale_by_freshness(options, resource).await
        }
        StaleCheck::Zenbus => {
            fetch_freshness(&options.static_href, options.static_auth.as_ref(), reqwest::Method::HEAD).await.map(
                |published| {
                    is_zenbus_stale(published.last_modified.as_deref(), resource.freshness.last_modified.as_deref())
                },
            )
        }
        StaleCheck::Pysae => is_pysae_stale(options, resource).await,
        StaleCheck::Cityway | StaleCheck::Opendatasoft => {
            let Some(loaded) = &resource.version else {
                return expired();
            };
            published_version(options).await.map(|published| published.as_ref() != Some(loaded))
        }
    };
    match result {
        Ok(stale) => stale,
        Err(error) => {
            log.warn("Failed to check GTFS staleness, relying on the last check", Some(&error));
            expired()
        }
    }
}

async fn is_stale_by_freshness(options: &SourceOptions, resource: &LoadedResource) -> Result<bool> {
    let href = &options.static_href;
    let mut published = fetch_freshness(href, options.static_auth.as_ref(), reqwest::Method::HEAD).await?;
    if published.last_modified.is_none() && published.etag.is_none() {
        published = fetch_freshness(href, options.static_auth.as_ref(), reqwest::Method::GET).await?;
    }
    Ok(published != resource.freshness)
}

async fn is_pysae_stale(options: &SourceOptions, resource: &LoadedResource) -> Result<bool> {
    let listing = pysae_listing_url(&options.static_href)?;
    let response = crate::http::get(&listing).timeout(LISTING_TIMEOUT).send().await?;
    if !response.status().is_success() {
        anyhow::bail!("Unable to list Pysae GTFS of '{listing}' (status {}).", response.status().as_u16());
    }
    let list: Vec<serde_json::Value> = serde_json::from_slice(&response.bytes().await?)?;
    pysae_is_stale(&list, resource.freshness.last_modified.as_deref())
}

pub fn pysae_listing_url(href: &str) -> Result<String> {
    let group = regex::Regex::new(r"/groups/([^/]+)/gtfs")
        .unwrap()
        .captures(href)
        .map(|captures| captures[1].to_owned())
        .ok_or_else(|| anyhow::anyhow!("No Pysae group in '{href}'."))?;
    let origin = url::Url::parse(href)?.origin().ascii_serialization();
    Ok(format!("{origin}/api/v4/groups/{group}/gtfs"))
}

pub fn pysae_is_stale(list: &[serde_json::Value], last_modified: Option<&str>) -> Result<bool> {
    let mut current: Option<&serde_json::Value> = None;
    for gtfs in list.iter().filter(|gtfs| !gtfs["published"].is_null()) {
        let newer = match current {
            None => true,
            Some(latest) => match (gtfs["published"].as_f64(), latest["published"].as_f64()) {
                (Some(a), Some(b)) => a > b,
                _ => gtfs["published"].as_str() > latest["published"].as_str(),
            },
        };
        if newer {
            current = Some(gtfs);
        }
    }
    let current = current.ok_or_else(|| anyhow::anyhow!("No published Pysae GTFS."))?;
    let modified = current["mod_time"]
        .as_str()
        .and_then(|value| value.parse::<jiff::Timestamp>().ok())
        .map(|timestamp| timestamp.as_millisecond().div_euclid(1000) * 1000);
    Ok(!same_instant(modified, parse_http_date(last_modified)))
}

async fn published_version(options: &SourceOptions) -> Result<Option<String>> {
    match options.stale_check {
        StaleCheck::Cityway => cityway_version(&options.static_href).await.map(Some),
        StaleCheck::Opendatasoft => opendatasoft_modified(&options.static_href).await.map(Some),
        StaleCheck::Freshness | StaleCheck::Zenbus | StaleCheck::Pysae => Ok(None),
    }
}

async fn cityway_version(href: &str) -> Result<String> {
    let info = cityway_info_url(href)?;
    let response = crate::http::get(&info).timeout(LISTING_TIMEOUT).send().await?;
    if !response.status().is_success() {
        anyhow::bail!("Unable to get Cityway dataset info from '{info}' (status {}).", response.status().as_u16());
    }
    let list: Vec<serde_json::Value> = serde_json::from_slice(&response.bytes().await?)?;
    cityway_published_version(&list)
}

pub fn cityway_info_url(href: &str) -> Result<String> {
    let mut url = url::Url::parse(href)?;
    let dataset = url
        .path()
        .strip_suffix("/download")
        .ok_or_else(|| anyhow::anyhow!("No Cityway download path in '{href}'."))?
        .to_owned();
    url.set_path(&format!("{dataset}/info"));
    Ok(url.into())
}

pub fn cityway_published_version(list: &[serde_json::Value]) -> Result<String> {
    let versions: Vec<&str> = list.iter().filter_map(|dataset| dataset["version"].as_str()).collect();
    if versions.is_empty() {
        anyhow::bail!("No Cityway dataset version.");
    }
    Ok(versions.join(","))
}

async fn opendatasoft_modified(href: &str) -> Result<String> {
    let metadata = opendatasoft_metadata_url(href)?;
    let response = crate::http::get(&metadata).timeout(LISTING_TIMEOUT).send().await?;
    if !response.status().is_success() {
        anyhow::bail!(
            "Unable to get Opendatasoft dataset metadata from '{metadata}' (status {}).",
            response.status().as_u16()
        );
    }
    let dataset: serde_json::Value = serde_json::from_slice(&response.bytes().await?)?;
    opendatasoft_published_modified(&dataset)
}

pub fn opendatasoft_metadata_url(href: &str) -> Result<String> {
    let dataset = regex::Regex::new(r"/datasets?/([^/]+)/")
        .unwrap()
        .captures(href)
        .map(|captures| captures[1].to_owned())
        .ok_or_else(|| anyhow::anyhow!("No Opendatasoft dataset in '{href}'."))?;
    let origin = url::Url::parse(href)?.origin().ascii_serialization();
    Ok(format!("{origin}/api/explore/v2.1/catalog/datasets/{dataset}"))
}

pub fn opendatasoft_published_modified(dataset: &serde_json::Value) -> Result<String> {
    dataset["metas"]["default"]["modified"]
        .as_str()
        .map(str::to_owned)
        .ok_or_else(|| anyhow::anyhow!("No modification date in Opendatasoft dataset metadata."))
}

pub fn is_zenbus_stale(published: Option<&str>, loaded: Option<&str>) -> bool {
    !same_instant(parse_http_date(published), parse_http_date(loaded))
}

fn tempfile_dir(id: &str) -> Result<PathBuf> {
    let base = std::env::temp_dir();
    for attempt in 0..100u32 {
        let candidate = base.join(format!("bt-gtfs_{id}_{}_{attempt}", std::process::id()));
        if std::fs::create_dir(&candidate).is_ok() {
            return Ok(candidate);
        }
    }
    anyhow::bail!("Unable to create a temporary directory")
}

pub fn trim_zip_trailing_bytes(path: &Path) -> Result<()> {
    const EOCD_SIGNATURE: u32 = 0x06054b50;
    const EOCD_MIN_LENGTH: usize = 22;
    const MAX_COMMENT_LENGTH: usize = 0xffff;
    let mut file = std::fs::OpenOptions::new().read(true).write(true).open(path)?;
    let size = file.metadata()?.len() as usize;
    let tail_length = size.min(EOCD_MIN_LENGTH + MAX_COMMENT_LENGTH);
    let mut tail = vec![0u8; tail_length];
    file.seek(SeekFrom::Start((size - tail_length) as u64))?;
    std::io::Read::read_exact(&mut file, &mut tail)?;
    if tail.len() < EOCD_MIN_LENGTH {
        return Ok(());
    }
    let search_end = tail.len() - EOCD_MIN_LENGTH;
    let search_start = search_end.saturating_sub(MAX_COMMENT_LENGTH);
    for offset in (search_start..=search_end).rev() {
        let signature = u32::from_le_bytes(tail[offset..offset + 4].try_into().unwrap());
        if signature != EOCD_SIGNATURE {
            continue;
        }
        let comment_length = u16::from_le_bytes(tail[offset + 20..offset + 22].try_into().unwrap()) as usize;
        let expected = offset + EOCD_MIN_LENGTH + comment_length;
        if expected < tail.len() {
            file.set_len((size - (tail.len() - expected)) as u64)?;
        }
        return Ok(());
    }
    Ok(())
}
