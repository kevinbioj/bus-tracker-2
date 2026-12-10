import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2 } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "971-karulis",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/ac89688b-252b-4b23-9e97-39226402cf2b",
		realtimeResourceHrefs: [],
		gtfsOptions: {
			computeShapeDistTraveled: "always",
			postLoad: (resource) => {
				resource.routes.forEach((route) => {
					route.agency.timeZone = "America/Guadeloupe";
				});
			},
		},
		getNetworkRef: () => "KARULIS",
	},
	{
		id: "971-tungt",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/dbfbff0f-46b6-44d5-a4d4-60d4ac645026",
		realtimeResourceHrefs: [],
		gtfsOptions: {
			computeShapeDistTraveled: "always",
			postLoad: (resource) => {
				resource.routes.forEach((route) => {
					route.agency.timeZone = "America/Guadeloupe";
				});
			},
		},
		getNetworkRef: () => "TUNGT",
		getDestination: (journey) => journey?.calls.at(-1)?.stop.name ?? journey?.trip.headsign,
	},
	{
		id: "972-sud-lib",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/sudlib.zip",
		realtimeResourceHrefs: ["https://pysae.com/api/v2/groups/sud_lib/gtfs-rt"],
		mode: "NO-TU",
		getNetworkRef: () => "SUD-LIB",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "974-alterneo",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://transport.data.gouv.fr/resources/80676/download",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/alterneo-civis-gtfs-rt-trip-update",
			"https://proxy.transport.data.gouv.fr/resource/alterneo-civis-gtfs-rt-vehicle-position",
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "ALTERNEO",
		getDestination: (journey) =>
			journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name ?? journey?.trip.headsign,
	},
	{
		id: "974-car-jaune",
		license: LICENCE_OUVERTE_2,
		...pysae("car-jaune"),
		getNetworkRef: () => "CAR-JAUNE",
	},
	{
		id: "974-citalis",
		staticResourceHref: "https://gtfs.bus-tracker.fr/citalis.zip",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "CITALIS",
	},
	{
		id: "974-karouest",
		...pysae("semto-2"),
		excludeScheduled: false,
		getNetworkRef: () => "KAROUEST",
		getDestination: lastServedStopName,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "outremer",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
