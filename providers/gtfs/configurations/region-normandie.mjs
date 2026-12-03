import { isPysaeStale, isZenbusStale } from "./shared/staleness.mjs";

const semoPositions = new Map();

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

const linePrefixToNetworkRef = new Map([
	["1", "NOMAD-14"], // 1XX -> Calvados
	["2", "NOMAD-27"], // 2XX -> Eure
	["3", "NOMAD-50"], // 3XX -> Manche
	["4", "NOMAD-61"], // 4XX -> Orne
	["5", "NOMAD-76"], // 5XX -> Seine-Maritime
]);

const lineIdsToNetworkRef = new Map([
	["1006979", "NOMAD-27"], // 216 -> Eure
	["1006959", "NOMAD-27"], // 228 -> Eure
	["1008217", "NOMAD-61"], // 401 -> Orne
	["1008229", "NOMAD-61"], // 407 -> Orne
	["1008231", "NOMAD-61"], // 408 -> Orne
	["1009747", "NOMAD-61"], // 423 -> Orne
	["1009928", "NOMAD-61"], // 424 -> Orne
	["1006919", "NOMAD-76"], // 527 -> Seine-Maritime
]);

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	//- NOMAD
	{
		id: "nomad-car",
		staticResourceHref: "https://gtfs.bus-tracker.fr/nomad.zip",
		realtimeResourceHrefs: [
			"https://api.atm.cityway.fr/dataflow/horaire-tc-tr/download?provider=NOMAD&dataFormat=GTFS-RT",
			"https://api.atm.cityway.fr/dataflow/vehicule-tc-tr/download?provider=NOMAD&dataFormat=GTFS-RT",
			"https://gtfs.bus-tracker.fr/gtfs-rt/nomad-geo3d/",
		],
		mode: "NO-TU",
		passedCallDetection: "VEHICLE",
		getAheadTime: () => 5 * 60,
		excludeScheduled: (trip) => ["530"].includes(trip.route.name),
		getNetworkRef: (journey, _, tripDescriptor) => {
			if (journey?.trip.route.name) {
				return linePrefixToNetworkRef.get(journey.trip.route.name[0]) ?? "NOMAD";
			}

			const routeId = tripDescriptor?.routeId ?? journey?.trip.route.id;
			return lineIdsToNetworkRef.get(routeId.split(":")[2]) ?? "NOMAD";
		},
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
		mapTripUpdate: (tripUpdate) => (tripUpdate.vehicle ? tripUpdate : undefined),
	},
	//- LiA
	{
		id: "lia",
		staticResourceHref: "https://gtfs.bus-tracker.fr/lia.zip",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/lia/"],
		mode: "NO-TU",
		getAheadTime: () => 60,
		excludeScheduled: (trip) => !["12", "13", "21", "60", "70", "71", "91", "FUNI", "NB"].includes(trip.route.id),
		getNetworkRef: () => "LIA",
		getDestination: (journey) => {
			const lastCall = journey?.calls.at(-1);
			if (lastCall === undefined || lastCall.status !== "SKIPPED") {
				return journey?.trip.headsign;
			}

			return journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name;
		},
		getVehicleRef: (vehicle) => vehicle?.id,
	},
	//- Cap Cotentin
	{
		id: "cap-cotentin",
		staticResourceHref: "https://pysae.com/api/v2/groups/transdev-cotentin/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/transdev-cotentin/gtfs-rt"],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "CAP-COTENTIN",
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
		getVoitureNumber: (journey) => {
			const block = journey?.trip.block;
			if (block === undefined) return;
			if (block.length === 4) return block;
			return block.slice(-2).padStart(2, "0");
		},
		getDestination: (journey) =>
			journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name ?? "Destination inconnue",
	},
	//- SEMO
	{
		id: "semo",
		staticResourceHref: "https://api.atm.cityway.fr/dataflow/offre-tc/download?provider=SEMO&dataFormat=GTFS",
		realtimeResourceHrefs: [
			"https://api.atm.cityway.fr/dataflow/horaire-tc-tr/download?provider=SEMO&dataFormat=GTFS-RT",
			"https://api.atm.cityway.fr/dataflow/vehicule-tc-tr/download?provider=SEMO&dataFormat=GTFS-RT",
			{
				href: "https://api.atm.cityway.fr/dataflow/info-transport/download?provider=SEMO&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		gtfsOptions: {
			computeShapeDistTraveled: "always",
		},
		mapVehiclePosition: (vehiclePosition) => {
			if (vehiclePosition.position === undefined || vehiclePosition.vehicle.id === undefined) return vehiclePosition;

			const { latitude, longitude } = vehiclePosition.position;
			const nowMs = Date.now();
			const nowSecs = Math.floor(nowMs / 1000);

			for (const [key, entry] of semoPositions) {
				if (nowMs - entry.seenAt > 3_600_000) semoPositions.delete(key);
			}

			const tracked = semoPositions.get(vehiclePosition.vehicle.id);
			if (tracked === undefined || tracked.latitude !== latitude || tracked.longitude !== longitude) {
				semoPositions.set(vehiclePosition.vehicle.id, { latitude, longitude, movedAt: nowSecs, seenAt: nowMs });
				vehiclePosition.timestamp = nowSecs;
				return vehiclePosition;
			}

			if (vehiclePosition.timestamp > tracked.movedAt) tracked.movedAt = Math.min(vehiclePosition.timestamp, nowSecs);
			tracked.seenAt = nowMs;
			vehiclePosition.timestamp = tracked.movedAt;
			return vehiclePosition;
		},
		getNetworkRef: () => "SEMO",
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
		getDestination: (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
	},
	//- Transurbain
	{
		id: "transurbain",
		staticResourceHref: "https://api.atm.cityway.fr/dataflow/offre-tc/download?provider=TRANSURBAIN&dataFormat=GTFS",
		realtimeResourceHrefs: [
			"https://api.atm.cityway.fr/dataflow/vehicule-tc-tr/download?provider=TRANSURBAIN&dataFormat=GTFS-RT",
			"https://api.atm.cityway.fr/dataflow/horaire-tc-tr/download?provider=TRANSURBAIN&dataFormat=GTFS-RT",
			{
				href: "https://api.atm.cityway.fr/dataflow/info-transport/download?provider=TRANSURBAIN&dataFormat=GTFS-RT&dataProfil=OPENDATA",
				pollMs: 120_000,
			},
		],
		mode: "NO-TU",
		// 2025/01/23 - stop_id values in the Vehicle Position feed match the stop_code GTFS field instead
		// of the stop_id field. For now, we rely on passing time to determine the current stop. This map
		// must be removed whenever this gets fixed upstream.
		mapVehiclePosition: (vehicle) => {
			vehicle.stopId = undefined;
			return vehicle;
		},
		getNetworkRef: () => "TRANSURBAIN",
		getVehicleRef: (vehicleDescriptor) => vehicleDescriptor?.id.padStart(2, "0"),
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
	},
	//- DeepMob
	{
		id: "deepmob",
		staticResourceHref: "https://api.atm.cityway.fr/dataflow/offre-tc/download?provider=DEEPMOB&dataFormat=GTFS",
		realtimeResourceHrefs: [
			"https://tud.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/vehicle-positions",
			"https://tud.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/trip-updates",
		],
		gtfsOptions: {
			mapRouteId: (routeId) => routeId.slice(nthIndexOf(routeId, ":", 2) + 1, nthIndexOf(routeId, ":", 3)),
			mapTripId: (tripId) => tripId.slice(nthIndexOf(tripId, ":", 2) + 1, nthIndexOf(tripId, ":", 3)),
			mapStopId: (stopId) => stopId.slice(nthIndexOf(stopId, ":", 3) + 1, nthIndexOf(stopId, ":", 4)),
			postLoad: (gtfs) => {
				// we load line 500 stops
				gtfs.stops.set("18003", { id: "18003", name: "Cité CTA", latitude: 49.888527, longitude: 1.138145 });
				gtfs.stops.set("18002", { id: "18002", name: "Archelles", latitude: 49.882573, longitude: 1.141027 });
				gtfs.stops.set("18006", { id: "18006", name: "Gare d'Arques", latitude: 49.880917, longitude: 1.133751 });
				gtfs.stops.set("18008", { id: "18008", name: "Saint-Julien", latitude: 49.881272, longitude: 1.129485 });
				gtfs.stops.set("18012", { id: "18012", name: "Place Lombardie", latitude: 49.881768, longitude: 1.126333 });
				gtfs.stops.set("18016", { id: "18016", name: "Rue du 11 Novembre", latitude: 49.886195, longitude: 1.123094 });
				gtfs.stops.set("18018", { id: "18018", name: "Rond-Point du Pont", latitude: 49.88952, longitude: 1.119379 });
				gtfs.stops.set("18014", { id: "18014", name: "Maison Rouge", latitude: 49.893518, longitude: 1.115705 });
				gtfs.stops.set("18220", { id: "18220", name: "Bel Horizon", latitude: 49.896363, longitude: 1.11058 });
				gtfs.stops.set("18217", { id: "18217", name: "Cité Petit", latitude: 49.898806, longitude: 1.105222 });
				gtfs.stops.set("18447", { id: "18447", name: "L'Éolienne", latitude: 49.902986, longitude: 1.095419 });
				gtfs.stops.set("18222", {
					id: "18222",
					name: "Mairie de Rouxmesnil",
					latitude: 49.904603,
					longitude: 1.092942,
				});
				gtfs.stops.set("18215", { id: "18215", name: "La Cavée", latitude: 49.906801, longitude: 1.090195 });
				gtfs.stops.set("18225", { id: "18225", name: "Rosendal", latitude: 49.910038, longitude: 1.085237 });
				gtfs.stops.set("18082", { id: "18082", name: "Saint-Pierre", latitude: 49.913661, longitude: 1.081603 });
				gtfs.stops.set("18031", { id: "18031", name: "Chanzy", latitude: 49.917598, longitude: 1.077191 });
				gtfs.stops.set("18030", { id: "18030", name: "Hôtel de Ville", latitude: 49.92351, longitude: 1.076644 });
				gtfs.stops.set("18256", { id: "18256", name: "Collège Delvincourt", latitude: 49.907529, longitude: 1.06885 });
				gtfs.stops.set("18246", { id: "18246", name: "Collège Braque", latitude: 49.912088, longitude: 1.072183 });
			},
		},
		mapTripUpdate: (tripUpdate) => {
			if (tripUpdate.stopTimeUpdate) {
				for (const stopTimeUpdate of tripUpdate.stopTimeUpdate) {
					if (stopTimeUpdate.stopId === "18548") {
						stopTimeUpdate.stopId = "18088";
					}
				}
			}
			return tripUpdate;
		},
		mode: "NO-TU",
		getNetworkRef: () => "DEEPMOB",
	},
	//- SNgo!
	{
		id: "sngo",
		staticResourceHref: "https://api.atm.cityway.fr/dataflow/offre-tc/download?provider=SNGO&dataFormat=GTFS",
		realtimeResourceHrefs: [
			"https://tnvs.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/trip-updates",
			"https://tnvs.geo3d.hanoverdisplays.com/api-1.0/gtfs-rt/vehicle-positions",
		],
		mode: "NO-TU",
		gtfsOptions: {
			computeShapeDistTraveled: "always",
			mapRouteId: (routeId) => routeId.slice(nthIndexOf(routeId, ":", 2) + 1, nthIndexOf(routeId, ":", 3)),
			mapTripId: (tripId) => tripId.slice(nthIndexOf(tripId, ":", 2) + 1, nthIndexOf(tripId, ":", 3)),
			mapStopId: (stopId) => stopId.slice(nthIndexOf(stopId, ":", 3) + 1, nthIndexOf(stopId, ":", 4)),
		},
		getNetworkRef: () => "SNGO",
	},
	//- SNgo! (navette Giverny)
	{
		id: "sngo-giverny",
		staticResourceHref: "https://pysae.com/api/v2/groups/SNGO-Giverny/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/SNGO-Giverny/gtfs-rt"],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "SNGO",
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
	},
	//- Astrobus
	{
		id: "astrobus",
		staticResourceHref: "https://zenbus.net/gtfs/static/download.zip?dataset=astrobus",
		isStaticResourceStale: isZenbusStale,
		realtimeResourceHrefs: ["https://zenbus.net/gtfs/rt/poll.proto?dataset=astrobus"],
		maxVehiclePositionAgeMs: 10 * 60_000,
		mode: "VP-ONLY",
		excludeScheduled: true,
		getNetworkRef: () => "ASTROBUS",
		getVehicleRef: () => undefined,
		getDestination: (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
	},
	//- RezoBus
	{
		id: "rezobus",
		staticResourceHref: "https://pysae.com/api/v2/groups/caux-seine-agglo/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/caux-seine-agglo/gtfs-rt"],
		gtfsOptions: { computeShapeDistTraveled: "if-missing" },
		mode: "NO-TU",
		getNetworkRef: () => "REZOBUS",
		getVehicleRef: (vehicle) => vehicle?.label,
		getDestination: (journey) =>
			journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name ?? journey?.trip.headsign,
	},
	//- Neva
	{
		id: "neva",
		staticResourceHref: "https://zenbus.net/gtfs/static/download.zip?dataset=granville",
		isStaticResourceStale: isZenbusStale,
		realtimeResourceHrefs: ["https://zenbus.net/gtfs/rt/poll.proto?dataset=granville"],
		maxVehiclePositionAgeMs: 10 * 60_000,
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "NEVA",
		getVehicleRef: () => undefined,
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
	},
	//- Ficibus
	{
		id: "ficibus",
		staticResourceHref: "https://gtfs.bus-tracker.fr/ficibus.zip",
		realtimeResourceHrefs: [
			"https://gtfs.bus-tracker.fr/gtfs-rt/ficibus/trip-updates",
			"https://gtfs.bus-tracker.fr/gtfs-rt/ficibus/vehicle-positions",
		],
		mode: "NO-TU",
		getNetworkRef: () => "FICIBUS",
		getVehicleRef: (vehicle) => vehicle?.id,
		getDestination: (journey, vehicle) => vehicle?.label ?? journey?.trip.headsign,
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
	},
	//- Némus
	{
		id: "flers",
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/7d399812-e018-4e35-b3ae-a5ba44c8ad91",
		realtimeResourceHrefs: [
			"https://flers-agglo.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/FLERS-5197-3181-6523/bin?network=104",
			"https://flers-agglo.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/FLERS-5197-3181-6523/bin?network=104",
		],
		mode: "NO-TU",
		getNetworkRef: () => "NEMUS",
	},
	//- MOCA
	{
		id: "moca",
		staticResourceHref: "https://pysae.com/api/v2/groups/moca/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/moca/gtfs-rt"],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "MOCA",
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
	},
	//- Hobus
	{
		id: "hobus",
		staticResourceHref: "https://pysae.com/api/v2/groups/hobus/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/hobus/gtfs-rt"],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "HOBUS",
		getVehicleRef: (descriptor) => descriptor?.label ?? undefined,
	},
	//- Bybus
	{
		id: "bybus",
		staticResourceHref: "https://pysae.com/api/v2/groups/keolis-bayeux/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/keolis-bayeux/gtfs-rt"],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "BYBUS",
		getVehicleRef: (vehicle) => vehicle.label ?? undefined,
	},
	//- i'Bus
	{
		id: "ibus",
		staticResourceHref: "https://zenbus.net/gtfs/static/download.zip?dataset=bernay",
		isStaticResourceStale: isZenbusStale,
		realtimeResourceHrefs: ["https://zenbus.net/gtfs/rt/poll.proto?dataset=bernay"],
		maxVehiclePositionAgeMs: 10 * 60_000,
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "IBUS",
		getVehicleRef: () => "227033",
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
	},
	//- Slambus
	{
		id: "slambus",
		staticResourceHref: "https://gtfs.bus-tracker.fr/private/saintlo.zip",
		staticAuth: {
			type: "basic",
			username: process.env.GTFS_PRIVATE_AUTH_USERNAME,
			password: process.env.GTFS_PRIVATE_AUTH_PASSWORD,
		},
		// staticResourceHref: "https://api.atm.cityway.fr/dataflow/offre-tc/download?provider=SLAM&dataFormat=GTFS",
		realtimeResourceHrefs: [
			`https://saintloagglo.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/${process.env.SLAMBUS_API_KEY}/bin`,
			`https://saintloagglo.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/${process.env.SLAMBUS_API_KEY}/bin`,
		],
		mode: "NO-TU",
		// gtfsOptions: {
		// 	mapRouteId: (routeId) => routeId.slice(nthIndexOf(routeId, ":", 2) + 1, nthIndexOf(routeId, ":", 3)),
		// 	mapTripId: (tripId) =>
		// 		tripId.slice(nthIndexOf(tripId, ":", 2) + 1, nthIndexOf(tripId, ":", 3)).replaceAll("x", "-"),
		// 	mapStopId: (stopId) =>
		// 		stopId.slice(nthIndexOf(stopId, ":", 3) + 1, nthIndexOf(stopId, ":", 4)).replaceAll("x", "-"),
		// },
		getNetworkRef: () => "SLAMBUS",
		getVehicleRef: (vehicle) => vehicle?.label?.padStart(2, "0"),
	},
	//- Vikibus
	{
		id: "vikibus",
		staticResourceHref: "https://gtfs.bus-tracker.fr/ccyn-yvetot.zip",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/ccyn/realtime"],
		excludeScheduled: true,
		mode: "NO-TU",
		mapVehiclePosition: (vehicle) => {
			if (/(?:DM|MISC|\d{6})-.+/.test(vehicle.trip?.routeId)) {
				vehicle.trip = undefined;
			}

			return vehicle;
		},
		getNetworkRef: () => "VIKIBUS",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	//- Altobus
	...(process.env.ALTOBUS_API_KEY
		? [
				{
					id: "altobus",
					staticResourceHref: `https://alto.maxtrip.fr/api/v1/Export/Gtfs/alto?apiKey=${process.env.ALTOBUS_API_KEY}`,
					realtimeResourceHrefs: [
						`https://alto.maxtrip.fr/api/v1/Export/GtfsRealtime/alto?apiKey=${process.env.ALTOBUS_API_KEY}`,
					],
					gtfsOptions: {
						mapTime: (time) => {
							const separator = time.indexOf(":");
							const hours = +time.slice(0, separator);
							return hours < 48 ? time : `${String(hours % 24).padStart(2, "0")}${time.slice(separator)}`;
						},
					},
					excludeScheduled: true,
					mode: "NO-TU",
					getNetworkRef: () => "ALTOBUS",
					getDestination: (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name,
					getVehicleRef: (vehicle) => vehicle?.id,
				},
			]
		: []),
	//- Bagnoles de l'Orne
	...(process.env.BOUBET_API_KEY
		? [
				{
					id: "bagnoles",
					staticResourceHref: "https://gtfs.bus-tracker.fr/private/bagnoles.zip",
					staticAuth: {
						type: "basic",
						username: process.env.GTFS_PRIVATE_AUTH_USERNAME,
						password: process.env.GTFS_PRIVATE_AUTH_PASSWORD,
					},
					realtimeResourceHrefs: [
						`https://boubet2.maxtrip.fr/api/v1/Export/GtfsRealtime/boubet?apiKey=${process.env.BOUBET_API_KEY}`,
					],
					mode: "NO-TU",
					getNetworkRef: () => "BAGNOLES",
					mapTripUpdate: (tripUpdate, gtfs) => {
						if (!gtfs.routes.has(tripUpdate.trip.routeId)) {
							return;
						}

						return tripUpdate;
					},
					mapVehiclePosition: (vehiclePosition, gtfs) => {
						if (!gtfs.routes.has(vehiclePosition.trip?.routeId)) {
							return;
						}

						return vehiclePosition;
					},
				},
			]
		: []),
	//- Argentan Bus
	{
		id: "argentan-bus",
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/bccfa3f2-ef45-4b9e-9586-7e117286bc60",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "ARGENTAN-BUS",
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
	},
	//- Cosibus
	{
		id: "cosibus",
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/ff3d0940-f19a-4981-b4b1-6ddbc9c6018f",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "COSIBUS",
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
	},
	//- Amibus
	{
		id: "amibus",
		staticResourceHref: "https://gtfs.bus-tracker.fr/vire-normandie.zip",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "AMIBUS-VIRE",
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
	},
	//- LeBus (Pont-Audemer)
	{
		id: "lebus",
		staticResourceHref: "https://gtfs.bus-tracker.fr/pontaudemer.zip",
		getNetworkRef: () => "LEBUS",
		mapLineRef: (lineRef) => lineRef.slice(nthIndexOf(lineRef, ":", 2) + 1, nthIndexOf(lineRef, ":", 3)),
		mapStopRef: (stopRef) => stopRef.slice(nthIndexOf(stopRef, ":", 3) + 1, nthIndexOf(stopRef, ":", 4)),
		mapTripRef: (tripRef) => tripRef.slice(nthIndexOf(tripRef, ":", 2) + 1, nthIndexOf(tripRef, ":", 3)),
	},
	//- Paluel navettes
	{
		id: "paluel-navettes",
		staticResourceHref: "https://pysae.com/api/v2/groups/keolis-navettes-paluel/gtfs/pub",
		isStaticResourceStale: isPysaeStale,
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/keolis-navettes-paluel/gtfs-rt"],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "PALUEL-NAVETTES",
		getVehicleRef: (vehicle) => vehicle?.label ?? undefined,
	},
	//- Bacs 76
	{
		id: "bac76",
		staticResourceHref: "https://gtfs.bus-tracker.fr/bac76.zip",
		realtimeResourceHrefs: [],
		gtfsOptions: {
			filterTrips: (trip) => {
				trip.block = trip.route.id;
				return trip;
			},
		},
		getNetworkRef: () => "BAC-76",
		getDestination: (journey) => journey?.calls.at(-1)?.stop.name,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "normandie",
	computeDelayMs: 10_000,
	sources,
};

export default configuration;
