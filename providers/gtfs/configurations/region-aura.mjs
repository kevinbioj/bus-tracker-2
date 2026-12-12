import { detachHubupServiceTrips } from "./shared/hubup.mjs";
import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2, ODBL } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";
import { zenbus } from "./shared/zenbus.mjs";

const clermontInterurbainLines = [
	"36", // E5
	"27", // E6
	"38", // P30
	"42", // P31
	"26", // P32
	"31", // P33
	"7", // P34
	"34", // P35
	"40", // P36
	"28", // P37
	"37", // P38
	"41", // P39
	"N-P", // P40
	"L31", // P41
	"L28", // P81
	"L29", // P82
	"L30", // P83
	"L32", // P84
	"L33", // P75
	"L34", // BeN
	"L36", // 110
	"L37", // 120
	"L38", // 130
	"L39", // 140
	"L40", // 150
	"L41", // 160
	"L42", // 170
	"L43", // 180
	"L44", // 190
	"L45", // 200
	"L46", // 210
	"L47", // 220
	"L48", // 230
	"L49", // 310
	"L50", // 410
	"L51", // 420
	"L52", // 430
];

const carsRegion = (provider, networkRef) => ({
	staticResourceHref: `https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=${provider}&dataFormat=gtfs`,
	realtimeResourceHrefs: [
		`https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider=${provider}&dataFormat=GTFS-RT&dataProfil=OPENDATA`,
		{
			href: `https://api.oura3.cityway.fr/dataflow/info-transport/download?provider=${provider}&dataFormat=GTFS-RT&dataProfil=OPENDATA`,
			pollMs: 120_000,
		},
	],
	getNetworkRef: () => networkRef,
	getAheadTime: () => 5 * 60,
	mapLineRef: (lineRef) => lineRef.split(":")[2],
	mapStopRef: (stopRef) => stopRef.split(":")[3],
	mapTripRef: (tripRef) => tripRef.split(":")[2],
});

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "annecy",
		license: ODBL,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/8b12f6db-9aa7-43dc-a179-013998a1c4c0",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "SIBRA",
	},
	{
		id: "aubenas",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://app.mecatran.com/utw/ws/gtfsfeed/static/aubenas?apiKey=6527571c533049035b6a0d41252853243b1f2a68",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/toutenbus/realtime"],
		mode: "NO-TU",
		mapVehiclePosition: detachHubupServiceTrips,
		getNetworkRef: () => "AUBENAS",
	},
	{
		id: "aura-e18",
		license: LICENCE_OUVERTE_2,
		// 2026-04-16 : use n-1 resource as n is broken
		staticResourceHref:
			"https://transport-data-gouv-fr-resource-history-prod.cellar-c2.services.clever-cloud.com/82545/82545.20260326.141119.892603.zip",
		// staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/974cede8-3a14-4c7b-b94d-b2655c31932e",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/montelibus-montelimar-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			"https://proxy.transport.data.gouv.fr/resource/montelibus-montelimar-gtfs-rt-vehicle-position?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "AURA-07",
		mapVehiclePosition: (vehicle) => {
			if (!vehicle.trip?.routeId?.startsWith("E")) {
				return;
			}

			delete vehicle.position.bearing;
			vehicle.vehicle.id = vehicle.vehicle.label;
			return vehicle;
		},
	},
	{
		id: "aura-express-x73",
		...pysae("x73"),
		excludeScheduled: false,
		getNetworkRef: () => "AURA-EXPRESS",
	},
	{
		id: "bourg-en-bresse",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/84267/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/rubis-bourg-en-bresse-gtfs-rt-vehicle-position",
			"https://proxy.transport.data.gouv.fr/resource/rubis-bourg-en-bresse-gtfs-rt-trip-update",
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "BOURG-EN-BRESSE",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "chabannes",
		staticResourceHref: "https://gtfs-rt.infra-hubup.fr/gtfs/revision/chabannes_current.zip",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/chabannes/realtime"],
		mode: "NO-TU",
		getNetworkRef: () => "CHABANNES",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "cars-region-allier",
		license: ODBL,
		...carsRegion("ALLIER", "AURA-03"),
	},
	{
		id: "cars-region-ardeche",
		license: ODBL,
		...carsRegion("ARDECHE", "AURA-07"),
		gtfsOptions: {
			filterTrips: (trip) => trip.route.name !== "E18",
		},
	},
	{
		id: "cars-region-isere",
		license: ODBL,
		...carsRegion("ISERE", "AURA-38"),
	},
	{
		id: "cars-region-puy-dome",
		license: ODBL,
		...carsRegion("PUY_DE_DOME", "AURA-63"),
	},
	{
		id: "cars-region-savoie",
		license: ODBL,
		...carsRegion("SAVOIE", "AURA-73"),
	},
	{
		id: "cars-region-transaltitude",
		license: ODBL,
		...carsRegion("TRANSALTITUDE", "TRANSALTITUDE"),
	},
	{
		id: "chambery",
		license: ODBL,
		staticResourceHref:
			"https://mwe.mecatran.com/utw/ws/gtfsfeed/static/chambery?apiKey=223f2f102c1242570d3f0231326a271940774f72&type=gtfs_urbain",
		realtimeResourceHrefs: [
			"https://mwe.mecatran.com/utw/ws/gtfsfeed/realtime/chambery?apiKey=223f2f102c1242570d3f0231326a271940774f72",
			"https://mwe.mecatran.com/utw/ws/gtfsfeed/vehicles/chambery?apiKey=223f2f102c1242570d3f0231326a271940774f72",
			{
				href: "https://mwe.mecatran.com/utw/ws/gtfsfeed/alerts/chambery?apiKey=223f2f102c1242570d3f0231326a271940774f72",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "SYNCHRO",
	},
	{
		id: "chamonix",
		license: LICENCE_OUVERTE_2,
		...pysae("chamonix-bus"),
		getNetworkRef: () => "CHAMONIX",
		getDestination: lastServedStopName,
	},
	{
		id: "clermont-f",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/clermont-ferrand.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/t2c-clermont-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		allowTripGuessing: true,
		gtfsOptions: { filterTrips: (trip) => !clermontInterurbainLines.includes(trip.route.id) },
		getNetworkRef: () => "T2C",
		mapTripUpdate: (tripUpdate) => {
			if (tripUpdate.vehicle === undefined || clermontInterurbainLines.includes(tripUpdate.trip.routeId)) {
				return;
			}

			tripUpdate.vehicle.id = tripUpdate.vehicle.label;
			return tripUpdate;
		},
	},
	{
		id: "clermont-f-int",
		staticResourceHref: "https://gtfs.bus-tracker.fr/clermont-ferrand.zip",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/t2c/realtime"],
		gtfsOptions: { filterTrips: (trip) => clermontInterurbainLines.includes(trip.route.id) },
		mode: "NO-TU",
		getNetworkRef: () => "T2C",
	},
	{
		id: "cluses",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/0602751c-36aa-445d-88e2-aa4c51c13205",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "ARVI",
	},
	{
		id: "evian",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/429c8587-676a-4ed3-8279-e67403bc36f4",
		realtimeResourceHrefs: [
			"https://evad.nuamouv.com/tempsreel/api/gtfs-rt/trip_update",
			"https://evad.nuamouv.com/tempsreel/api/gtfs-rt/vehicle_position",
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "EVIAN",
		mapLineRef: (lineRef) => lineRef.split("-")[0],
	},
	{
		id: "grenoble-sma",
		staticResourceHref: "https://gtfs.bus-tracker.fr/grenoble-sma.zip",
		realtimeResourceHrefs: [{ href: "https://data.mobilites-m.fr/api/gtfs/realtime/alert/SMA", pollMs: 500_000 }],
		gtfsOptions: { filterTrips: (trip) => trip.route.agency.id !== "TPV" },
		getNetworkRef: () => "TAG",
		getOperatorRef: (journey) => journey?.trip.route.agency.id,
	},
	{
		id: "grenoble-tpv",
		staticResourceHref: "https://gtfs.bus-tracker.fr/grenoble-sma.zip",
		realtimeResourceHrefs: [
			"https://gtfs-rt.infra-hubup.fr/voiron/realtime",
			{ href: "https://data.mobilites-m.fr/api/gtfs/realtime/alert/SMA", pollMs: 500_000 },
		],
		mode: "NO-TU",
		gtfsOptions: { filterTrips: (trip) => trip.route.agency.id === "TPV" },
		mapTripUpdate: (tripUpdate) => {
			if (tripUpdate.trip.tripId) tripUpdate.trip.tripId = `TPV${tripUpdate.trip.tripId}`;
			if (tripUpdate.trip.routeId) tripUpdate.trip.routeId = `TPV${tripUpdate.trip.routeId}`;
			tripUpdate.stopTimeUpdate?.forEach((stopTimeUpdate) => {
				if (stopTimeUpdate.stopId) stopTimeUpdate.stopId = `TPV${stopTimeUpdate.stopId}`;
			});

			return tripUpdate;
		},
		mapVehiclePosition: (vehicle) => {
			if (vehicle.trip?.tripId) vehicle.trip.tripId = `TPV${vehicle.trip.tripId}`;
			if (vehicle.trip?.routeId) vehicle.trip.routeId = `TPV${vehicle.trip.routeId}`;
			if (vehicle.stopId) vehicle.stopId = `TPV${vehicle.stopId}`;
			return vehicle;
		},
		getNetworkRef: () => "TAG",
		getOperatorRef: () => "TPV",
		getVehicleRef: (vehicle) => {
			if (vehicle?.id.startsWith("u_")) {
				return;
			}

			return vehicle?.label;
		},
	},
	{
		id: "issoire",
		...zenbus("agglopaysdissoire"),
		excludeScheduled: false,
		getNetworkRef: () => "ISSOIRE",
	},
	{
		id: "montbrison",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/4536fa0a-b880-47ba-9f94-42a6303e584b",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "MONTBRISON",
		getDestination: (journey) => journey?.calls.at(-1)?.stop.name,
	},
	{
		id: "montlucon",
		license: ODBL,
		staticResourceHref: "https://saeiv-p01.navocap.com/NvpGTFS/72/api/static/getzip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/maelis-montlucon-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			"https://proxy.transport.data.gouv.fr/resource/maelis-montlucon-gtfs-rt-vehicle-position?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		mode: "NO-TU",
		getNetworkRef: () => "MONTLUCON",
	},
	{
		id: "montelimar",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/974cede8-3a14-4c7b-b94d-b2655c31932e",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/montelibus-montelimar-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			"https://proxy.transport.data.gouv.fr/resource/montelibus-montelimar-gtfs-rt-vehicle-position?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		gtfsOptions: {
			filterTrips: (trip) => !trip.route.id.startsWith("E"),
		},
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "MONTELIMAR",
		mapTripUpdate: (tripUpdate) => {
			if (tripUpdate.trip.routeId?.startsWith("E")) {
				return;
			}

			return tripUpdate;
		},
		mapVehiclePosition: (vehicle) => {
			if (vehicle.trip?.routeId?.startsWith("E")) {
				return;
			}

			delete vehicle.position.bearing;
			vehicle.vehicle.id = vehicle.vehicle.label;
			return vehicle;
		},
	},
	{
		id: "morzine-avoriaz",
		...pysae("skibus_morzine-avoriaz"),
		excludeScheduled: false,
		getNetworkRef: () => "MORZINE-AVORIAZ",
		getDestination: lastServedStopName,
	},
	{
		id: "moulins",
		license: LICENCE_OUVERTE_2,
		...pysae("moulins"),
		getNetworkRef: () => "MOULINS",
		getDestination: lastServedStopName,
	},
	{
		id: "porte-isere",
		license: ODBL,
		...pysae("keolis-9cc4"),
		getNetworkRef: () => "RUBAN",
		getDestination: (journey) => journey?.trip?.headsign?.replace(`LIGNE ${journey?.trip?.route.name} - `, ""),
	},
	{
		id: "puy-en-velay",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://geoportail.lepuyenvelay.fr/data/gtfs/urbain/gtfs_urbain.zip",
		realtimeResourceHrefs: [],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "PUY-EN-VELAY",
	},
	{
		id: "roanne",
		license: ODBL,
		staticResourceHref:
			"https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=STAR&dataFormat=GTFS&dataProfil=OPENDATA",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/roanne/"],
		mode: "NO-TU",
		mapLineRef: (lineRef) => {
			const unsirized = lineRef.split(":")[2];
			const indexOfX = unsirized.indexOf("x");
			if (indexOfX === -1) {
				return unsirized;
			}
			return unsirized.slice(0, indexOfX);
		},
		getNetworkRef: () => "ROANNE",
		getDestination: (journey, vehicle) =>
			vehicle?.label ?? journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
		getVehicleRef: (vehicle) => vehicle?.id,
	},
	{
		id: "rumilly",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/9ba40024-aa3c-4e5c-b065-47eef0edf4e6",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/jybus-rumilly-gtfs-rt-service-alert?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			"https://proxy.transport.data.gouv.fr/resource/jybus-rumilly-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			"https://proxy.transport.data.gouv.fr/resource/jybus-rumilly-gtfs-rt-vehicle-position?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		mode: "NO-TU",
		getNetworkRef: () => "RUMILLY",
	},
	{
		id: "st-die-des-vosges",
		...pysae("saint-die-des-vosges"),
		getNetworkRef: () => "ST-DIE-DES-VOSGES",
	},
	{
		id: "st-etienne",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://api.stas3.cityway.fr/dataflow/offre-tc/download?provider=STAS&dataFormat=GTFS",
		realtimeResourceHrefs: [
			"https://api.stas3.cityway.fr/dataflow/horaire-tc-tr/download?provider=STAS&dataFormat=GTFS-RT",
			"https://api.stas3.cityway.fr/dataflow/vehicule-tc-tr/download?provider=STAS&dataFormat=GTFS-RT",
			{
				href: "https://api.stas3.cityway.fr/dataflow/info-transport/download?provider=STAS&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		mode: "NO-TU",
		getNetworkRef: () => "STAS",
		getDestination: lastServedStopName,
		// Le flux d'alertes désigne lignes et arrêts par leur identifiant NeTEx (STAS:Line:50).
		mapAlert: (alert) => {
			for (const entity of alert.informedEntity ?? []) {
				entity.routeId = entity.routeId?.replace(/^STAS:Line:/, "");
				entity.stopId = entity.stopId?.replace(/^STAS:StopPoint:/, "");
			}

			return alert;
		},
	},
	{
		id: "valence",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/46bf6b5c-68c1-4198-a982-caeee88540a3",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/citea-valence-gtfs-rt-vehicle-position",
			"https://proxy.transport.data.gouv.fr/resource/citea-valence-gtfs-rt-trip-update",
		],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		excludeScheduled: true,
		getNetworkRef: () => "CITEA",
	},
	{
		id: "valloire",
		...pysae("valloire"),
		getNetworkRef: () => "VALLOIRE",
	},
	{
		id: "vichy",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://h36.hanoverdisplays.com/keolis_vichy/gtfs/prod/GTFS_Prod_keolis_vichy.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/mobivie-vichy-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			"https://proxy.transport.data.gouv.fr/resource/mobivie-vichy-gtfs-rt-vehicle-position?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		mode: "NO-TU",
		excludeScheduled: true,
		mapVehiclePosition: (vehicle) => {
			vehicle.vehicle.id = vehicle.vehicle.label;
			return vehicle;
		},
		getNetworkRef: () => "MOBIVIE",
	},
	{
		id: "vienne",
		license: ODBL,
		staticResourceHref:
			"https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/vienne-mobi/exports/medias.zip",
		realtimeResourceHrefs: [
			"https://feed-vienne-mobi.ratpdev.com/GTFS-RT/gtfs-rt.bin",
			{ href: "https://notify.ratpdev.com/api/networks/VIENNE%20MOBI/alerts/gtfsrt", pollMs: 120_000 },
		],
		mode: "NO-TU",
		getNetworkRef: () => "VIENNE",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "aura",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
