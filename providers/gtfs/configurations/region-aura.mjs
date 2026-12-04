import { isPysaeStale, isZenbusStale } from "./shared/staleness.mjs";

function nthIndexOf(input, pattern, n) {
	const length = input.length;
	let i = -1;
	let j = n;
	while (j-- && i++ < length) {
		i = input.indexOf(pattern, i);
		if (i < 0) break;
	}
	return i;
}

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

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "annecy",
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/8b12f6db-9aa7-43dc-a179-013998a1c4c0",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "SIBRA",
	},
	{
		id: "aubenas",
		staticResourceHref:
			"https://app.mecatran.com/utw/ws/gtfsfeed/static/aubenas?apiKey=6527571c533049035b6a0d41252853243b1f2a68",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/toutenbus/realtime"],
		mode: "NO-TU",
		mapVehiclePosition: (vehicle) => {
			if (/(?:DM|\d{6})-.+/.test(vehicle.trip?.routeId)) {
				vehicle.trip = undefined;
			}

			return vehicle;
		},
		getNetworkRef: () => "AUBENAS",
	},
	{
		id: "aura-e18",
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
		staticResourceHref: "https://pysae.com/api/v2/groups/x73/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/x73/gtfs-rt"],
		mode: "NO-TU",
		getNetworkRef: () => "AURA-EXPRESS",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "bourg-en-bresse",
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
		staticResourceHref: "https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=ALLIER&dataFormat=gtfs",
		realtimeResourceHrefs: [
			"https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider=ALLIER&dataFormat=GTFS-RT&dataProfil=OPENDATA",
			{
				href: "https://api.oura3.cityway.fr/dataflow/info-transport/download?provider=ALLIER&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "AURA-03",
		getAheadTime: () => 5 * 60,
		mapLineRef: (lineRef) => lineRef.split(":")[2],
		mapStopRef: (stopRef) => stopRef.split(":")[3],
		mapTripRef: (tripRef) => tripRef.split(":")[2],
	},
	{
		id: "cars-region-ardeche",
		staticResourceHref: "https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=ARDECHE&dataFormat=gtfs",
		realtimeResourceHrefs: [
			"https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider=ARDECHE&dataFormat=GTFS-RT&dataProfil=OPENDATA",
			{
				href: "https://api.oura3.cityway.fr/dataflow/info-transport/download?provider=ARDECHE&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		gtfsOptions: {
			filterTrips: (trip) => trip.route.name !== "E18",
		},
		getNetworkRef: () => "AURA-07",
		getAheadTime: () => 5 * 60,
		mapLineRef: (lineRef) => lineRef.split(":")[2],
		mapStopRef: (stopRef) => stopRef.split(":")[3],
		mapTripRef: (tripRef) => tripRef.split(":")[2],
	},
	{
		id: "cars-region-isere",
		staticResourceHref: "https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=ISERE&dataFormat=gtfs",
		realtimeResourceHrefs: [
			"https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider=ISERE&dataFormat=GTFS-RT&dataProfil=OPENDATA",
			{
				href: "https://api.oura3.cityway.fr/dataflow/info-transport/download?provider=ISERE&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "AURA-38",
		getAheadTime: () => 5 * 60,
		mapLineRef: (lineRef) => lineRef.split(":")[2],
		mapStopRef: (stopRef) => stopRef.split(":")[3],
		mapTripRef: (tripRef) => tripRef.split(":")[2],
	},
	{
		id: "cars-region-puy-dome",
		staticResourceHref: "https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=PUY-DE-DOME&dataFormat=gtfs",
		realtimeResourceHrefs: [
			"https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider=PUY-DE-DOME&dataFormat=GTFS-RT&dataProfil=OPENDATA",
			{
				href: "https://api.oura3.cityway.fr/dataflow/info-transport/download?provider=PUY-DE-DOME&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "AURA-63",
		getAheadTime: () => 5 * 60,
		mapLineRef: (lineRef) => lineRef.split(":")[2],
		mapStopRef: (stopRef) => stopRef.split(":")[3],
		mapTripRef: (tripRef) => tripRef.split(":")[2],
	},
	{
		id: "cars-region-savoie",
		staticResourceHref: "https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=SAVOIE&dataFormat=GTFS",
		realtimeResourceHrefs: [
			"https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider=SAVOIE&dataFormat=GTFS-RT",
			"https://api.oura3.cityway.fr/dataflow/info-transport/download?provider=SAVOIE&dataFormat=GTFS-RT",
		],
		getNetworkRef: () => "AURA-73",
		getAheadTime: () => 5 * 60,
		mapLineRef: (lineRef) => lineRef.split(":")[2],
		mapStopRef: (stopRef) => stopRef.split(":")[3],
		mapTripRef: (tripRef) => tripRef.split(":")[2],
	},
	{
		id: "cars-region-transaltitude",
		staticResourceHref:
			"https://api.oura3.cityway.fr/dataflow/offre-tc/download?provider=TRANSALTITUDE&dataFormat=gtfs",
		realtimeResourceHrefs: [
			"https://api.oura3.cityway.fr/dataflow/horaire-tr/download?provider=TRANSALTITUDE&dataFormat=GTFS-RT&dataProfil=OPENDATA",
			{
				href: "https://api.oura3.cityway.fr/dataflow/info-transport/download?provider=TRANSALTITUDE&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "TRANSALTITUDE",
		getAheadTime: () => 5 * 60,
		mapLineRef: (lineRef) => lineRef.split(":")[2],
		mapStopRef: (stopRef) => stopRef.split(":")[3],
		mapTripRef: (tripRef) => tripRef.split(":")[2],
	},
	{
		id: "chambery",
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
		staticResourceHref: "https://pysae.com/api/v2/groups/chamonix-bus/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/chamonix-bus/gtfs-rt"],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "CHAMONIX",
		getDestination: (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
	},
	{
		id: "clermont-f",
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
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/0602751c-36aa-445d-88e2-aa4c51c13205",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "ARVI",
	},
	{
		id: "evian",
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
		realtimeResourceHrefs: [],
		gtfsOptions: { filterTrips: (trip) => trip.route.agency.id !== "TPV" },
		getNetworkRef: () => "TAG",
		getOperatorRef: (journey) => journey?.trip.route.agency.id,
	},
	{
		id: "grenoble-tpv",
		staticResourceHref: "https://gtfs.bus-tracker.fr/grenoble-sma.zip",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/voiron/realtime"],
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
		staticResourceHref: "https://zenbus.net/gtfs/static/download.zip?dataset=agglopaysdissoire",
		isStaticResourceStale: isZenbusStale,
		realtimeResourceHrefs: ["https://zenbus.net/gtfs/rt/poll.proto?dataset=agglopaysdissoire"],
		maxVehiclePositionAgeMs: 10 * 60_000,
		mode: "NO-TU",
		getNetworkRef: () => "ISSOIRE",
		getVehicleRef: () => undefined,
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
	},
	{
		id: "montbrison",
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/4536fa0a-b880-47ba-9f94-42a6303e584b",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "MONTBRISON",
		getDestination: (journey) => journey?.calls.at(-1)?.stop.name,
	},
	{
		id: "montlucon",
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
		staticResourceHref: "https://pysae.com/api/v2/groups/skibus_morzine-avoriaz/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/skibus_morzine-avoriaz/gtfs-rt"],
		mode: "NO-TU",
		getNetworkRef: () => "MORZINE-AVORIAZ",
		getDestination: (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "moulins",
		staticResourceHref: "https://api.pysae.com/api/v4/groups/moulins/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://api.pysae.com/api/v4/groups/moulins/gtfs-rt"],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "MOULINS",
		getVehicleRef: (vehicle) => vehicle?.label,
		getDestination: (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
	},
	{
		id: "porte-isere",
		staticResourceHref: "https://pysae.com/api/v2/groups/keolis-9cc4/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/keolis-9cc4/gtfs-rt"],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "RUBAN",
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
		getDestination: (journey) => journey?.trip?.headsign?.replace(`LIGNE ${journey?.trip?.route.name} - `, ""),
	},
	{
		id: "puy-en-velay",
		staticResourceHref: "https://geoportail.lepuyenvelay.fr/data/gtfs/urbain/gtfs_urbain.zip",
		realtimeResourceHrefs: [],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "PUY-EN-VELAY",
	},
	{
		id: "roanne",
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
		staticResourceHref: "https://pysae.com/api/v2/groups/saint-die-des-vosges/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/saint-die-des-vosges/gtfs-rt"],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "ST-DIE-DES-VOSGES",
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
	},
	{
		id: "st-etienne",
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
		getDestination: (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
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
		staticResourceHref: "https://pysae.com/api/v2/groups/valloire/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/valloire/gtfs-rt"],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "VALLOIRE",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "vichy",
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
