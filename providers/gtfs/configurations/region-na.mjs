import { lastServedStopName } from "./shared/journey.mjs";
import { pysae } from "./shared/pysae.mjs";
import { nthIndexOf } from "./shared/refs.mjs";
import { zenbus } from "./shared/zenbus.mjs";

const d30bdxZenbusVehiclesMap = new Map([
	["zenbus:Vehicle:4861307275706368:LOC", "166033"],
	["zenbus:Vehicle:4805196849872896:LOC", "196030"],
	["zenbus:Vehicle:4874152314929152:LOC", "256001"],
	["zenbus:Vehicle:4810821377982464:LOC", "256002"],
]);

const rrtlAgenciesToNetwork = new Map([
	["10", "COURALIN"],
	["11", "VITENVILLE"],
	["12", "ZEN-EN-BUS"],
	["13", "MAREMNE-ADOUR"],
	["14", "NA-40"],
	["15", "NA-47"],
	["16", "BISCAROSSE"],
	["17", "COTE-LANDES"],
	["18", "TARUSATE"],
	["31", "MAREMNE-ADOUR"], // Scolaires
	["32", "NA-40"], // Scolaires
	["34", "BISCAROSSE"], // Scolaires
]);

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "30direct-bordeaux",
		...zenbus("bordeaux-navettes-aeroport"),
		mapVehiclePosition: (vehicle) =>
			Temporal.Now.instant()
				.since(Temporal.Instant.fromEpochMilliseconds(vehicle.timestamp * 1000))
				.total("minutes") < 60
				? vehicle
				: undefined,
		getNetworkRef: () => "30D-BORDEAUX",
		getDestination: lastServedStopName,
		getVehicleRef: (vehicle) => (vehicle?.id ? d30bdxZenbusVehiclesMap.get(vehicle.id) : undefined),
	},
	{
		id: "agen",
		...pysae("agen"),
		getNetworkRef: () => "TEMPOBUS",
		getDestination: lastServedStopName,
	},
	{
		id: "angouleme",
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/021fd4a3-ba9a-4d78-aa65-71d4d289f389",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/mobius-angouleme?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		excludeScheduled: true,
		getNetworkRef: () => "ANGOULEME",
		getVehicleRef: (vehicle) => vehicle?.label,
		isValidJourney: (journey) => journey.vehicleRef !== undefined,
	},
	{
		id: "basque-adour",
		staticResourceHref:
			"https://app.mecatran.com/utw/ws/gtfsfeed/static/txiktxak?apiKey=0f64273f070b7d4621002040646e180d374e5373",
		realtimeResourceHrefs: [
			"https://app.mecatran.com/utw/ws/gtfsfeed/realtime/txiktxak?apiKey=0f64273f070b7d4621002040646e180d374e5373",
			{
				href: "https://app.mecatran.com/utw/ws/gtfsfeed/alerts/txiktxak?apiKey=0f64273f070b7d4621002040646e180d374e5373",
				pollMs: 120_000,
			},
		],
		excludeScheduled: true,
		getNetworkRef: () => "TXIKTXAK",
		getVehicleRef: () => undefined,
		getAheadTime: () => 120,
	},
	{
		id: "calibus",
		...pysae("calibus"),
		excludeScheduled: false,
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "CALIBUS",
	},
	{
		id: "la-rochelle",
		staticResourceHref:
			"https://www.pigma.org/public/opendata/nouvelle_aquitaine_mobilites/publication/ca_la_rochelle-aggregated-gtfs.zip",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/yelo/"],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "YELO",
		getVehicleRef: (vehicle) => vehicle?.id,
		getDestination: (journey, vehicle) =>
			vehicle?.label ?? journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1),
	},
	{
		id: "limoges",
		staticResourceHref:
			"https://www.pigma.org/public/opendata/nouvelle_aquitaine_mobilites/publication/ca_limoges_metropole-aggregated-gtfs.zip",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/limoges/trip-updates"],
		gtfsOptions: { computeShapeDistTraveled: "if-missing" },
		getNetworkRef: () => "LIMOGES",
		mapLineRef: (lineRef) => lineRef.split(":")[2],
		mapStopRef: (stopRef) => stopRef.split(":")[2],
		mapTripRef: (tripRef) => tripRef.split(":")[2],
	},
	{
		id: "na-19-transdevlr19",
		...pysae("transdev-lignes-regulieres-correze"),
		getNetworkRef: () => "NA-19",
	},
	{
		id: "na-79",
		...pysae("deux-sevres"),
		getAheadTime: () => 5 * 60,
		getNetworkRef: () => "NA-79",
		getDestination: lastServedStopName,
	},
	{
		id: "niort",
		staticResourceHref:
			"https://www.pigma.org/public/opendata/nouvelle_aquitaine_mobilites/publication/ca_du_niortais-aggregated-gtfs.zip",
		realtimeResourceHrefs: [
			"https://gtfs.bus-tracker.fr/gtfs-rt/niort/trip-updates",
			"https://gtfs.bus-tracker.fr/gtfs-rt/niort/vehicle-positions",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "NIORT",
		getVehicleRef: (vehicle) => vehicle?.id,
		getDestination: (journey, vehicle) => vehicle?.label ?? journey?.trip.headsign,
		mapLineRef: (lineRef) => lineRef.split(":")[2],
	},
	{
		id: "niort-int",
		...pysae("tanlib"),
		getNetworkRef: () => "NIORT",
		mapLineRef: (lineRef) => `INT-${lineRef}`,
	},
	{
		id: "poitiers",
		staticResourceHref:
			"https://data.grandpoitiers.fr/data-fair/api/v1/datasets/offre-de-transport-du-reseau-vitalis/metadata-attachments/gtfs.zip",
		realtimeResourceHrefs: [
			"https://data.grandpoitiers.fr/data-fair/api/v1/datasets/offre-de-transport-du-reseau-vitalis/metadata-attachments/poitiers.pbf",
		],
		getNetworkRef: () => "VITALIS",
	},
	{
		id: "respire",
		...zenbus("iledere75923021"),
		excludeScheduled: false,
		getNetworkRef: () => "RESPIRE",
		getDestination: lastServedStopName,
	},
	{
		id: "rrtl",
		staticResourceHref: "https://gtfs-rt.infra-hubup.fr/rrtl/current/gtfs",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/rrtl/realtime"],
		gtfsOptions: {
			filterTrips: (trip) => rrtlAgenciesToNetwork.has(trip.route.agency.id),
		},
		mode: "NO-TU",
		getNetworkRef: (journey) => rrtlAgenciesToNetwork.get(journey?.trip.route.agency.id),
		getVehicleRef: (vehicle) => vehicle?.label,
		getDestination: lastServedStopName,
	},
	{
		id: "saintes",
		...zenbus("buss-cdasaintes"),
		getNetworkRef: () => "SAINTES",
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "na",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
