import { LICENCE_OUVERTE_2, ODBL } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "ardenne",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/80451/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/fluo-tac-ardenne-gtfs-rt?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		getNetworkRef: () => "ARDENNE",
	},
	{
		id: "chalons-en-champagne",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/80457/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/fluo-sitac-chalons-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		gtfsOptions: {
			filterTrips: (trip) => trip.route.id !== "Flex",
		},
		getNetworkRef: () => "CHALONS-EN-CHAMPAGNE",
	},
	{
		id: "epinal",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/80461/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/fluo-imagine-epinal-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "EPINAL",
	},
	{
		id: "fluo68",
		...pysae("fluo68-transdev"),
		getNetworkRef: () => "FLUO-68",
	},
	{
		id: "luneville",
		license: ODBL,
		...pysae("luneo"),
		getNetworkRef: () => "LUNEO",
	},
	{
		id: "thionville",
		license: LICENCE_OUVERTE_2,
		...pysae("smitu"),
		getNetworkRef: () => "CITELINE",
	},
	{
		id: "metz",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://data.lemet.fr/documents/LEMET-gtfs.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/lemet-metz-gtfs-rt-trip-update",
			"https://proxy.transport.data.gouv.fr/resource/lemet-metz-gtfs-rt-vehicle-position",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "LEMET",
	},
	{
		id: "nancy",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/stan.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/fluo-stan-nancy-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		getNetworkRef: () => "STAN",
	},
	{
		id: "nancy-sub",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/80431/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/fluo-sub-nancy-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "NANCY-SUB",
	},
	{
		id: "reims",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://www.datagrandest.fr/metadata/fluo-grand-est/FR-200052264-T0031-0000/fluo-grand-est-rei-gtfs.zip",
		realtimeResourceHrefs: ["https://proxy.transport.data.gouv.fr/resource/fluo-citura-reims-gtfs-rt"],
		gtfsOptions: {
			filterTrips: (trip) => !["23", "C", "E1", "E2", "E3", "E4", "E5", "E6", "E7"].includes(trip.route.id),
		},
		excludeScheduled: true,
		getNetworkRef: () => "GRM",
	},
	{
		id: "reims-express",
		...pysae("transdev-4k4N"),
		getNetworkRef: () => "GRM",
		getVehicleRef: (vehicle) => {
			if (vehicle?.label === "newVehicle") return;
			return vehicle?.label ?? undefined;
		},
	},
	{
		id: "saint-dizier",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/80477/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "SAINT-DIZIER",
	},
	{
		id: "solea",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/mulhouse.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/solea-mulhouse-gtfs-rt?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			{
				href: "https://proxy.transport.data.gouv.fr/resource/solea-mulhouse-gtfs-rt-service-alert?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
				pollMs: 120_000,
			},
		],
		excludeScheduled: (journey) => journey.route.id === "93",
		getNetworkRef: () => "SOLEA",
		// Le flux d'alertes désigne lignes et arrêts par leur identifiant NeTEx (SITRAM:Line:16).
		mapAlert: (alert) => {
			for (const entity of alert.informedEntity ?? []) {
				entity.routeId = entity.routeId?.replace(/^SITRAM:Line:/, "");
				entity.stopId = entity.stopId?.replace(/^SITRAM:StopPoint:/, "");
			}

			return alert;
		},
	},
	{
		id: "strasbourg",
		staticResourceHref: "https://gtfs.bus-tracker.fr/cts.zip",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/cts/trip-updates"],
		excludeScheduled: true,
		getNetworkRef: () => "CTS",
		mapLineRef: (lineRef) => lineRef.split("-")[0],
	},
	{
		id: "toul",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/80463/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/fluo-colibri-terres-touloises-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		getNetworkRef: () => "TOUL",
	},
	{
		id: "troyes",
		license: ODBL,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/764e07f3-4297-44ac-810e-f3db295dbef6",
		realtimeResourceHrefs: [
			"https://transport.data.gouv.fr/resources/81544/download",
			"https://transport.data.gouv.fr/resources/81543/download",
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "TCAT",
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "ge",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
