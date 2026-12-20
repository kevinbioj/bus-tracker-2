use crate::static_gtfs::resource::{is_zenbus_stale, pysae_is_stale, pysae_listing_url};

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
