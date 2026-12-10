import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2, ODBL } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "blois",
		license: ODBL,
		staticResourceHref: "https://fr.ftp.opendatasoft.com/centrevaldeloire/OKINAGTFS/GTFS_AO/BLOIS.zip",
		realtimeResourceHrefs: [
			"https://app.mecatran.com/utw/ws/gtfsfeed/realtime/blois?apiKey=7a0d1031460836674e76041e7a78011813347f04",
			"https://app.mecatran.com/utw/ws/gtfsfeed/vehicles/blois?apiKey=7a0d1031460836674e76041e7a78011813347f04",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "AZALYS",
		getVehicleRef: (vehicle) => vehicle?.label,
		getDestination: lastServedStopName,
	},
	{
		id: "bourges",
		license: ODBL,
		staticResourceHref: "https://gtfs.bus-tracker.fr/bourges-agglobus.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/agglobus-bourges-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			{
				href: "https://proxy.transport.data.gouv.fr/resource/agglobus-bourges-gtfs-rt-alerts?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "BOURGES",
	},
	{
		id: "chartres",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/8d4c3e5c-1702-4649-b47a-b16c6016dcc6",
		realtimeResourceHrefs: [
			"https://navineo.filibus.sae-chartres.ovh:4435/ProfilGtfsRt2_0RSProducer-FILIBUS/VehiclePosition.pb",
			"https://navineo.filibus.sae-chartres.ovh:4435/ProfilGtfsRt2_0RSProducer-FILIBUS/TripUpdate.pb",
			"https://navineo.filibus.sae-chartres.ovh:4435/ProfilGtfsRt2_0RSProducer-FILIBUS/Alert.pb",
		],
		mode: "NO-TU",
		getNetworkRef: () => "CHARTRES",
		getDestination: (journey) =>
			journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name ?? journey?.trip.headsign,
	},
	{
		id: "chateauroux",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://data.chateauroux-metropole.fr/api/v2/catalog/datasets/reseau-de-bus-urbain_horizon/alternative_exports/gtfs_20260901_zip",
		realtimeResourceHrefs: [
			"https://gtfs.bus-tracker.fr/gtfs-rt/chateauroux/trip-updates",
			"https://gtfs.bus-tracker.fr/gtfs-rt/chateauroux/vehicle-positions",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "CHATEAUROUX",
		getVehicleRef: (vehicle) => vehicle?.id,
		getDestination: (journey, vehicle) => vehicle?.label ?? journey?.trip.headsign,
	},
	{
		id: "dreux",
		license: ODBL,
		staticResourceHref: "https://fr.ftp.opendatasoft.com/centrevaldeloire/OKINAGTFS/GTFS_AO/DREUX.zip",
		realtimeResourceHrefs: [
			"https://gtfs.bus-tracker.fr/gtfs-rt/dreux/trip-updates",
			"https://gtfs.bus-tracker.fr/gtfs-rt/dreux/vehicle-positions",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "LINEAD",
		getVehicleRef: (vehicle) => vehicle?.id,
		getDestination: (journey, vehicle) => vehicle?.label ?? journey?.trip.headsign,
	},
	{
		id: "montargis",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/39240e80-d3f4-4702-ba93-520fae414649",
		realtimeResourceHrefs: [
			"https://gtfs.bus-tracker.fr/gtfs-rt/amelys/trip-updates",
			"https://gtfs.bus-tracker.fr/gtfs-rt/amelys/vehicle-positions",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "MONTARGIS",
		getVehicleRef: (vehicle) => vehicle?.id,
		getDestination: (journey, vehicle) => vehicle?.label ?? journey?.trip.headsign,
	},
	{
		id: "orleans",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://chouette.enroute.mobi/api/v1/datas/keolis_orleans.gtfs.zip",
		realtimeResourceHrefs: [
			"https://ara-api.enroute.mobi/tao/gtfs/trip-updates",
			"https://ara-api.enroute.mobi/tao/gtfs/vehicle-positions",
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "TAO",
		mapLineRef: (lineRef) => lineRef.slice("ORLEANS:Line:".length),
		mapStopRef: (stopRef) => stopRef.slice("ORLEANS:StopArea:".length),
		mapTripRef: (tripRef) => tripRef.replace(/(ORLEANS|chouette):VehicleJourney:/, ""),
		mapVehiclePosition: (vehicle) => {
			vehicle.currentStopSequence = undefined;
			vehicle.stopId = undefined;
			return vehicle;
		},
	},
	{
		id: "remi-28",
		license: ODBL,
		...pysae("eure-et-loir-mobilite"),
		excludeScheduled: false,
		getNetworkRef: () => "REMI-28",
		getVehicleRef: (vehicle) => +vehicle?.label || undefined,
	},
	{
		id: "remi-37",
		license: ODBL,
		...pysae("remi-37"),
		excludeScheduled: false,
		getNetworkRef: () => "REMI-37",
		getVehicleRef: (vehicle) => +vehicle?.label || undefined,
	},
	{
		id: "remi-41",
		license: ODBL,
		...pysae("remi-41"),
		excludeScheduled: false,
		getNetworkRef: () => "REMI-41",
		getVehicleRef: (vehicle) => +vehicle?.label || undefined,
	},
	{
		id: "remi-45",
		license: ODBL,
		...pysae("remi-45"),
		excludeScheduled: false,
		getNetworkRef: () => "REMI-45",
		getVehicleRef: (vehicle) => +vehicle?.label || undefined,
	},
	{
		id: "tours",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://data.tours-metropole.fr/api/v2/catalog/datasets/horaires-temps-reel-gtfsrt-reseau-filbleu-tmvl/alternative_exports/filbleu_gtfszip",
		realtimeResourceHrefs: [
			"https://data.filbleu.fr/ws-tr/gtfs-rt/opendata/trip-updates",
			"https://data.filbleu.fr/ws-tr/gtfs-rt/opendata/vehicle-positions",
			{ href: "https://data.filbleu.fr/ws-tr/gtfs-rt/opendata/service-alerts", pollMs: 120_000 },
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "FILBLEU",
		mapLineRef: (lineRef) => lineRef.slice(lineRef.lastIndexOf(":") + 1),
		mapStopRef: (stopRef) => stopRef.slice(stopRef.lastIndexOf(":") + 1),
	},
	{
		id: "vendome",
		license: LICENCE_OUVERTE_2,
		...pysae("vendome"),
		getNetworkRef: () => "MOVE",
	},
	{
		id: "vierzon",
		license: ODBL,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/87091347-c7fa-4e63-8fb5-005891ece43b",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/le-vib-vierzon-gtfs-rt-trip-update",
			"https://proxy.transport.data.gouv.fr/resource/le-vib-vierzon-gtfs-rt-vehicle-position",
			{ href: "https://proxy.transport.data.gouv.fr/resource/le-vib-vierzon-gtfs-rt-alerts", pollMs: 120_000 },
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "LEVIB",
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "cvl",
	computeDelayMs: 20_000,
	sources,
};

export default configuration;
