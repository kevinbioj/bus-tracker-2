import { LICENCE_OUVERTE_1 } from "./shared/licenses.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "bordeaux",
		license: LICENCE_OUVERTE_1,
		staticResourceHref:
			"https://bdx.mecatran.com/utw/ws/gtfsfeed/static/bordeaux?apiKey=opendata-bordeaux-metropole-flux-gtfs-rt",
		realtimeResourceHrefs: [
			"https://bdx.mecatran.com/utw/ws/gtfsfeed/vehicles/bordeaux?apiKey=opendata-bordeaux-metropole-flux-gtfs-rt",
			"https://bdx.mecatran.com/utw/ws/gtfsfeed/realtime/bordeaux?apiKey=opendata-bordeaux-metropole-flux-gtfs-rt",
			{
				href: "https://bdx.mecatran.com/utw/ws/gtfsfeed/alerts/bordeaux?apiKey=opendata-bordeaux-metropole-flux-gtfs-rt",
				pollMs: 120_000,
			},
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "TBM",
		getVehicleRef: (vehicle) => {
			if (vehicle?.id.startsWith("ineo")) return vehicle?.id.split(":")[1];
			return !Number.isNaN(+vehicle?.label) ? vehicle?.label : undefined;
		},
		getDestination: (journey) => {
			const lastCall = journey?.calls.at(-1);
			if (lastCall === undefined || lastCall.status === "SCHEDULED") return journey?.trip.headsign;
			return journey.calls.findLast((call) => call.status === "SCHEDULED")?.stop.name ?? "HAUT  LE  PIED";
		},
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "bordeaux",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
