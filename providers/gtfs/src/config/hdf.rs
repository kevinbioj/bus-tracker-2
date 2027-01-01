use super::feeds::tdg_proxy;
use super::shared::{
    cityway, constant, constant_operator, detach_hubup_service_trips, id_vehicle_ref, label_vehicle_ref,
    last_served_stop_name, licence_ouverte_2, odbl, rt, rt_polled, source, split_nth, split_nth_or_undefined, zenbus,
};
use super::{Configuration, ExcludeScheduled, JourneyView, Mode, SourceOptions};
use crate::realtime::rt::VehicleDescriptor;
use crate::util::js::js_slice;

fn slice_three(vehicle: Option<&VehicleDescriptor>, _: Option<&JourneyView>) -> Option<String> {
    Some(js_slice(vehicle?.id.as_deref()?, 3, None).to_owned())
}

fn oisemob(kind: &str, provider: &str, format: &str) -> String {
    format!("https://api.oisemob.cityway.fr/dataflow/{kind}/download?provider={provider}&dataFormat={format}")
}

fn oisemob_static(provider: &str) -> String {
    format!(
        "https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider={provider}&dataFormat=GTFS&dataProfil=OPENDATA"
    )
}

fn oise(id: &'static str, provider: &'static str) -> SourceOptions {
    let mut source = cityway(
        id,
        licence_ouverte_2(),
        &oisemob("offre-tc", provider, "GTFS"),
        vec![rt(&oisemob("vehicule-tc-tr", provider, "GTFS-RT")), rt(&oisemob("horaire-tc-tr", provider, "GTFS-RT"))],
    );
    source.exclude_scheduled = ExcludeScheduled::Always;
    source.mode = Mode::NoTu;
    source.get_network_ref = constant("OISE");
    source.get_operator_ref = Some(constant_operator(provider));
    source.get_vehicle_ref = Some(Box::new(slice_three));
    source
}

fn cars_hdf(id: &'static str, href: &str, network_ref: &'static str) -> SourceOptions {
    let mut source = source(id, None, href, vec![]);
    source.get_network_ref = constant(network_ref);
    source.get_destination = Some(last_served_stop_name());
    source
}

fn third_segment(value: &mut Option<String>) {
    if let Some(current) = value.as_deref() {
        *value = split_nth(current, ":", 3);
    }
}

pub fn configuration() -> Configuration {
    let mut amiens = source(
        "amiens",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/fr/datasets/r/5bc8b7dc-0d4e-48e7-b2ec-eccfe3702c19",
        vec![
            rt("https://proxy.transport.data.gouv.fr/resource/ametis-amiens-gtfs-rt-vehicle-position"),
            rt("https://proxy.transport.data.gouv.fr/resource/ametis-amiens-gtfs-rt-trip-update"),
        ],
    );
    amiens.exclude_scheduled = ExcludeScheduled::Always;
    amiens.mode = Mode::VpOnly;
    amiens.get_network_ref = constant("AMETIS");

    let mut arras = source(
        "arras",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/4ded8fb3-a38d-45c5-b4a7-a2f6ac17ba4f",
        vec![],
    );
    arras.get_network_ref = constant("ARTIS");

    let mut beauvais = cityway(
        "beauvais",
        licence_ouverte_2(),
        &oisemob_static("COROLIS_URB"),
        vec![
            rt(&oisemob("vehicule-tc-tr", "COROLIS_URB", "gtfs-rt")),
            rt(&oisemob("horaire-tc-tr", "COROLIS_URB", "gtfs-rt")),
        ],
    );
    beauvais.exclude_scheduled = ExcludeScheduled::Always;
    beauvais.mode = Mode::NoTu;
    beauvais.get_network_ref = constant("COROLIS");
    beauvais.get_vehicle_ref = Some(Box::new(slice_three));

    let mut boulogne = source(
        "boulogne",
        licence_ouverte_2(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/boulogne/exports/medias.zip",
        vec![
            rt(&tdg_proxy("marineo-boulonnais-gtfs-rt-trip-update")),
            rt_polled(&tdg_proxy("marineo-boulonnais-gtfs-rt-alerts"), 120_000),
        ],
    );
    boulogne.get_network_ref = constant("MARINEO");
    boulogne.get_destination = Some(last_served_stop_name());
    label_vehicle_ref(&mut boulogne);

    let mut calais = zenbus("calais", "sitac-calais-rt", None, None);
    calais.mode = Mode::VpOnly;
    calais.get_network_ref = constant("SITAC");

    const GEOCATALOGUE: &str = "https://geocatalogue.hautsdefrance.fr/gtfs";
    let mut cars_aisne = cars_hdf("cars-hdf-02", &format!("{GEOCATALOGUE}/RHDF_GTFS_COM_02.zip"), "HDF-02");
    cars_aisne.gtfs.filter_trips = Some(Box::new(|view| !view.route.id.ends_with("_TAD")));
    let cars_nord_1 = cars_hdf("cars-hdf-59-1", &format!("{GEOCATALOGUE}/RHDF_GTFS_COM_SCO_59_P1.zip"), "HDF-59");
    let cars_nord_2 = cars_hdf("cars-hdf-59-2", &format!("{GEOCATALOGUE}/RHDF_GTFS_COM_SCO_59_P2.zip"), "HDF-59");
    let cars_nord_3 = cars_hdf("cars-hdf-59-3", &format!("{GEOCATALOGUE}/RHDF_GTFS_COM_SCO_59_P3A.zip"), "HDF-59");
    let cars_nord_4 = cars_hdf("cars-hdf-59-4", &format!("{GEOCATALOGUE}/RHDF_GTFS_COM_SCO_59_P4.zip"), "HDF-59");
    let cars_pas_de_calais = cars_hdf("cars-hdf-62", &format!("{GEOCATALOGUE}/RHDF_GTFS_COM_62.zip"), "HDF-62");
    let cars_somme = cars_hdf(
        "cars-hdf-80",
        "https://sig.hautsdefrance.fr/ext/opendata/Transport/GTFS/80/RHDF_GTFS_COM_80.zip",
        "HDF-80",
    );

    let mut clermont = cityway(
        "clermont",
        licence_ouverte_2(),
        &oisemob_static("LEBUS"),
        vec![rt(&oisemob("horaire-tc-tr", "LEBUS", "gtfs-rt")), rt(&oisemob("vehicule-tc-tr", "LEBUS", "gtfs-rt"))],
    );
    clermont.exclude_scheduled = ExcludeScheduled::Always;
    clermont.mode = Mode::NoTu;
    clermont.get_network_ref = constant("CLERMONT-60");

    let mut estrees = cityway(
        "estrees",
        licence_ouverte_2(),
        &oisemob_static("HOPLA"),
        vec![rt(&oisemob("vehicule-tc-tr", "HOPLA", "gtfs-rt")), rt(&oisemob("horaire-tc-tr", "HOPLA", "gtfs-rt"))],
    );
    estrees.exclude_scheduled = ExcludeScheduled::When(Box::new(|route| route.id.ends_with("TAD")));
    estrees.mode = Mode::NoTu;
    estrees.get_network_ref = constant("ESTREES");
    estrees.get_vehicle_ref = Some(Box::new(slice_three));
    estrees.get_destination = Some(Box::new(|journey, _| split_nth(journey?.headsign()?, " - ", 0)));

    let mut flandres = source(
        "coeur-flandres",
        licence_ouverte_2(),
        "https://gtfs-rt.infra-hubup.fr/hopbus/current/revision/gtfs",
        vec![rt("https://gtfs-rt.infra-hubup.fr/hopbus/realtime")],
    );
    flandres.gtfs.filter_trips = Some(Box::new(|view| {
        if view.trip.direction == 2 {
            view.trip.direction = 1;
        }
        true
    }));
    flandres.gtfs.import_all_stops = true;
    flandres.mode = Mode::NoTu;
    flandres.map_vehicle_position = Some(Box::new(detach_hubup_service_trips));
    flandres.get_network_ref = constant("HOP-BUS");
    label_vehicle_ref(&mut flandres);

    let mut compiegne = cityway(
        "compiegne",
        licence_ouverte_2(),
        &oisemob_static("TIC_URB"),
        vec![rt(&oisemob("vehicule-tc-tr", "TIC_URB", "gtfs-rt")), rt(&oisemob("horaire-tc-tr", "TIC_URB", "gtfs-rt"))],
    );
    compiegne.exclude_scheduled = ExcludeScheduled::Always;
    compiegne.mode = Mode::NoTu;
    compiegne.get_network_ref = constant("TIC");
    compiegne.get_vehicle_ref = Some(Box::new(slice_three));

    let mut compiegne_int = cityway(
        "compiegne-int",
        licence_ouverte_2(),
        &oisemob_static("TIC_INT"),
        vec![rt(&oisemob("vehicule-tc-tr", "TIC_INT", "gtfs-rt")), rt(&oisemob("horaire-tc-tr", "TIC_INT", "gtfs-rt"))],
    );
    compiegne_int.mode = Mode::NoTu;
    compiegne_int.get_network_ref = constant("TIC");
    compiegne_int.get_vehicle_ref = Some(Box::new(slice_three));

    let mut creil = cityway(
        "creil",
        licence_ouverte_2(),
        &oisemob_static("AXO"),
        vec![rt(&oisemob("horaire-tc-tr", "AXO", "gtfs-rt")), rt(&oisemob("vehicule-tc-tr", "AXO", "gtfs-rt"))],
    );
    creil.exclude_scheduled = ExcludeScheduled::Always;
    creil.mode = Mode::NoTu;
    creil.get_network_ref = constant("AXO");
    creil.get_vehicle_ref = Some(Box::new(slice_three));

    let mut noyon = cityway(
        "noyon",
        licence_ouverte_2(),
        &oisemob_static("LIBBUS"),
        vec![rt(&oisemob("horaire-tc-tr", "LIBBUS", "gtfs-rt")), rt(&oisemob("vehicule-tc-tr", "LIBBUS", "gtfs-rt"))],
    );
    noyon.mode = Mode::NoTu;
    noyon.get_network_ref = constant("NOYON");
    noyon.get_vehicle_ref = Some(Box::new(slice_three));

    let mut douai =
        source("douai", odbl(), "https://www.data.gouv.fr/fr/datasets/r/99cf5e2f-87c2-4ff1-bc0d-32f04cc213ab", vec![]);
    douai.get_network_ref = constant("EVEOLE");

    let mut dunkerque = source(
        "dunkerque",
        odbl(),
        "https://gtfs.bus-tracker.fr/059-dkbus.zip",
        vec![rt("https://gtfs.bus-tracker.fr/gtfs-rt/dunkerque/")],
    );
    dunkerque.exclude_scheduled = ExcludeScheduled::Always;
    dunkerque.get_network_ref = constant("DKBUS");

    let mut laon = source(
        "laon",
        licence_ouverte_2(),
        "https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/tul-gares/exports/medias.zip",
        vec![],
    );
    laon.get_network_ref = constant("LAON");
    laon.get_destination = Some(last_served_stop_name());

    let mut lens = source(
        "lens-bethune",
        odbl(),
        "https://chouette.enroute.mobi/api/v1/datas/opendata/gtfs.zip",
        vec![rt("https://ara-api.enroute.mobi/tadao_production/gtfs")],
    );
    lens.mode = Mode::NoTu;
    lens.get_network_ref = constant("TADAO");

    let trio1 = oise("oise-trio1", "TRIO1");
    let ko2 = oise("oise-ko2", "KO2");
    let trio3 = oise("oise-trio3", "TRIO3");
    let rio4 = oise("oise-rio4", "RIO4");

    let mut saint_omer = source(
        "saint-omer",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/a490d239-942a-4206-bed5-cef5a2007bcd",
        vec![
            rt(&tdg_proxy("mouveo-saint-omer-gtfs-rt-vehicle-position")),
            rt(&tdg_proxy("mouveo-saint-omer-gtfs-rt-trip-update")),
        ],
    );
    saint_omer.mode = Mode::NoTu;
    saint_omer.get_network_ref = constant("SAINT-OMER");
    id_vehicle_ref(&mut saint_omer);
    saint_omer.map_line_ref = Some(Box::new(|line_ref| {
        if line_ref.contains("geo") { split_nth_or_undefined(line_ref, "_", 0) } else { line_ref.to_owned() }
    }));

    let mut saint_quentin = source(
        "saint-quentin",
        licence_ouverte_2(),
        "https://www.data.gouv.fr/api/1/datasets/r/42e3ea9d-251e-47c1-988d-f7227f0e2d0f",
        vec![],
    );
    saint_quentin.get_network_ref = constant("SAINT-QUENTIN");

    let mut tohm = cityway(
        "tohm",
        None,
        &oisemob_static("TOHM"),
        vec![rt(&oisemob("vehicule-tc-tr", "TOHM", "gtfs-rt")), rt(&oisemob("horaire-tc-tr", "TOHM", "gtfs-rt"))],
    );
    tohm.mode = Mode::NoTu;
    tohm.get_network_ref = constant("TOHM");
    tohm.get_vehicle_ref = Some(Box::new(|vehicle, _| Some(vehicle?.id.as_deref()?.replacen("KOI", "", 1))));

    let mut valenciennes = source(
        "valenciennes",
        licence_ouverte_2(),
        "https://gtfs.bus-tracker.fr/059-transvilles.zip",
        vec![rt("https://ara-api.enroute.mobi/transvilles/gtfs")],
    );
    valenciennes.gtfs.always_compute_shape_dist_traveled = true;
    valenciennes.mode = Mode::NoTu;
    valenciennes.get_network_ref = constant("VALENCIENNES");
    valenciennes.map_vehicle_position = Some(Box::new(|mut vehicle, _| {
        third_segment(&mut vehicle.stop_id);
        if let Some(trip) = vehicle.trip.as_mut() {
            third_segment(&mut trip.trip_id);
            third_segment(&mut trip.route_id);
        }
        Some(vehicle)
    }));
    valenciennes.map_trip_update = Some(Box::new(|mut trip_update, _| {
        for update in &mut trip_update.stop_time_update {
            third_segment(&mut update.stop_id);
        }
        third_segment(&mut trip_update.trip.trip_id);
        third_segment(&mut trip_update.trip.route_id);
        Some(trip_update)
    }));

    Configuration {
        id: "hdf",
        compute_delay_ms: 30_000,
        sources: vec![
            amiens,
            arras,
            beauvais,
            boulogne,
            calais,
            cars_aisne,
            cars_nord_1,
            cars_nord_2,
            cars_nord_3,
            cars_nord_4,
            cars_pas_de_calais,
            cars_somme,
            clermont,
            flandres,
            compiegne,
            compiegne_int,
            creil,
            douai,
            dunkerque,
            estrees,
            laon,
            lens,
            noyon,
            trio1,
            ko2,
            trio3,
            rio4,
            saint_omer,
            saint_quentin,
            tohm,
            valenciennes,
        ],
    }
}
