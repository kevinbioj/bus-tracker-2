use super::support::{SHAPES, base_files, import};
use crate::config::ImportOptions;

#[test]
fn keeps_the_code_of_a_station_apart_from_those_of_its_platforms() {
    let gtfs = import(
        base_files(
            "route_id,service_id,trip_id,trip_headsign,direction_id,shape_id\nline:1,service,original,Terminus,0,shape:original\n",
            "trip_id,arrival_time,departure_time,stop_id,stop_sequence\noriginal,08:00:00,08:00:00,A1,1\noriginal,08:10:00,08:10:00,B1,2\noriginal,08:20:00,08:20:00,C,3\noriginal,08:30:00,08:30:00,D1,4\noriginal,08:40:00,08:40:00,D2,5\n",
            SHAPES,
            "UTC",
            "stop_id,stop_name,stop_lat,stop_lon,stop_code,location_type,parent_station\n\
             A,Coded station,0,0,100,1,\nA1,Coded station,0,0,101,0,A\n\
             B,Codeless station,0,0.01,,1,\nB1,Codeless station,0,0.01,201,0,B\n\
             C,Lone stop,0,0.02,300,0,\n\
             D1,Siblings,0,0.03,401,0,\nD2,Siblings,0,0.03,402,0,\n",
        ),
        &ImportOptions::default(),
    );
    let code_of = |name: &str| gtfs.stop_areas.values().find(|area| &*area.name == name).unwrap().code.as_deref();
    assert_eq!(code_of("Coded station"), Some("100"));
    assert_eq!(code_of("Codeless station"), None);
    assert_eq!(code_of("Lone stop"), Some("300"));
    assert_eq!(code_of("Siblings"), None);
}
