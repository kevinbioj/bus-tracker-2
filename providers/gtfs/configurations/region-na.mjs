import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2, ODBL } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";
import { nthIndexOf } from "./shared/refs.mjs";
import { zenbus } from "./shared/zenbus.mjs";

const d30bdxZenbusVehiclesMap = new Map([
	["4861307275706368", "166033"],
	["4805196849872896", "196030"],
	["4874152314929152", "256001"],
	["4810821377982464", "256002"],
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
		license: ODBL,
		...zenbus("bordeaux-navettes-aeroport", { vehicles: d30bdxZenbusVehiclesMap }),
		mapVehiclePosition: (vehicle) =>
			Temporal.Now.instant()
				.since(Temporal.Instant.fromEpochMilliseconds(vehicle.timestamp * 1000))
				.total("minutes") < 60
				? vehicle
				: undefined,
		getNetworkRef: () => "30D-BORDEAUX",
		getDestination: lastServedStopName,
	},
	{
		id: "agen",
		license: LICENCE_OUVERTE_2,
		...pysae("agen"),
		getNetworkRef: () => "TEMPOBUS",
		getDestination: lastServedStopName,
	},
	{
		id: "angouleme",
		license: ODBL,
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
		license: ODBL,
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
		license: ODBL,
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
		license: ODBL,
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
		license: ODBL,
		...pysae("transdev-lignes-regulieres-correze"),
		getNetworkRef: () => "NA-19",
	},
	{
		id: "na-79",
		license: ODBL,
		...pysae("deux-sevres"),
		getAheadTime: () => 5 * 60,
		getNetworkRef: () => "NA-79",
		getDestination: lastServedStopName,
	},
	{
		id: "niort",
		license: ODBL,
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
		license: ODBL,
		staticResourceHref:
			"https://data.grandpoitiers.fr/data-fair/api/v1/datasets/offre-de-transport-du-reseau-vitalis/metadata-attachments/gtfs.zip",
		realtimeResourceHrefs: [
			"https://data.grandpoitiers.fr/data-fair/api/v1/datasets/offre-de-transport-du-reseau-vitalis/metadata-attachments/poitiers.pbf",
		],
		getNetworkRef: () => "VITALIS",
	},
	{
		id: "respire",
		license: ODBL,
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
		license: ODBL,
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
