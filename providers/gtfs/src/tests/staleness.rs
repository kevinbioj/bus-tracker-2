use crate::static_gtfs::resource::{
    cityway_info_url, cityway_published_version, is_zenbus_stale, opendatasoft_metadata_url,
    opendatasoft_published_modified, pysae_is_stale, pysae_listing_url,
};

fn versions() -> Vec<serde_json::Value> {
    serde_json::from_str(
        r#"[
            { "_id": "a", "mod_time": "2026-11-12T14:56:23.034000Z", "published": 1763002836 },
            { "_id": "b", "mod_time": "2026-11-13T16:29:24.943000Z", "published": 1763085658 },
            { "_id": "c", "mod_time": "2026-11-14T09:00:00.000000Z", "published": null }
        ]"#,
    )
    .unwrap()
}

#[test]
fn lists_pysae_gtfs_on_the_host_of_the_static_resource() {
    assert_eq!(
        pysae_listing_url("https://api.pysae.com/api/v4/groups/agen/gtfs/pub").unwrap(),
        "https://api.pysae.com/api/v4/groups/agen/gtfs"
    );
    assert_eq!(
        pysae_listing_url("https://pysae.com/api/v2/groups/airbus-nantes/gtfs/pub").unwrap(),
        "https://pysae.com/api/v4/groups/airbus-nantes/gtfs"
    );
}

#[test]
fn compares_the_last_published_pysae_gtfs_with_the_loaded_resource() {
    assert!(!pysae_is_stale(&versions(), Some("Fri, 13 Nov 2026 16:29:24 GMT")).unwrap());
    assert!(pysae_is_stale(&versions(), Some("Thu, 12 Nov 2026 14:56:23 GMT")).unwrap());
}

#[test]
fn fails_when_the_pysae_group_has_no_published_gtfs() {
    assert!(pysae_is_stale(&versions()[2..], None).is_err());
}

#[test]
fn compares_zenbus_last_modified_as_dates() {
    assert!(!is_zenbus_stale(Some("Thu, 1 Jan 2026 03:00:00 GMT"), Some("Thu, 01 Jan 2026 03:00:00 GMT")));
    assert!(is_zenbus_stale(Some("Thu, 1 Jan 2026 03:00:00 GMT"), Some("Wed, 31 Dec 2025 03:00:00 GMT")));
}

#[test]
fn cityway_info_url_replaces_download() {
    assert_eq!(
        cityway_info_url(
            "https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=AXO&dataFormat=GTFS&dataProfil=OPENDATA"
        )
        .unwrap(),
        "https://api.oisemob.cityway.fr/dataflow/offre-tc/info?provider=AXO&dataFormat=GTFS&dataProfil=OPENDATA"
    );
    assert!(cityway_info_url("https://example.com/gtfs.zip").is_err());
}

#[test]
fn cityway_version_joins_datasets() {
    let list: Vec<serde_json::Value> = serde_json::from_str(
        r#"[{ "provider": "SEMO", "version": "20261221_596" }, { "provider": "SEMO", "version": "20261228_12" }]"#,
    )
    .unwrap();
    assert_eq!(cityway_published_version(&list).unwrap(), "20261221_596,20261228_12");
    assert!(cityway_published_version(&[]).is_err());
}

#[test]
fn opendatasoft_metadata_url_finds_the_dataset() {
    assert_eq!(
        opendatasoft_metadata_url(
            "https://data.tours-metropole.fr/api/v2/catalog/datasets/filbleu-tmvl/alternative_exports/filbleu_gtfszip"
        )
        .unwrap(),
        "https://data.tours-metropole.fr/api/explore/v2.1/catalog/datasets/filbleu-tmvl"
    );
    assert_eq!(
        opendatasoft_metadata_url(
            "https://data.toulouse-metropole.fr/explore/dataset/tisseo-gtfs/files/fc1d/download/"
        )
        .unwrap(),
        "https://data.toulouse-metropole.fr/api/explore/v2.1/catalog/datasets/tisseo-gtfs"
    );
}

#[test]
fn opendatasoft_modified_reads_default_metas() {
    let dataset: serde_json::Value =
        serde_json::from_str(r#"{ "metas": { "default": { "modified": "2026-12-21T03:15:49+00:00" } } }"#).unwrap();
    assert_eq!(opendatasoft_published_modified(&dataset).unwrap(), "2026-12-21T03:15:49+00:00");
    assert!(opendatasoft_published_modified(&serde_json::json!({})).is_err());
}
