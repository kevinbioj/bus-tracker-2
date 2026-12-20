/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "caen",
		staticResourceHref: "https://gtfs.bus-tracker.fr/twisto-20261218.zip",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/caen/"],
		gtfsOptions: {
			computeShapeDistTraveled: "always",
		},
		excludeScheduled: (trip) => {
			const lineAsNumber = parseInt(trip.route.name, 10);
			if (lineAsNumber === 42) return false;
			return Number.isNaN(lineAsNumber) || lineAsNumber < 100;
		},
		mode: "NO-TU",
		getNetworkRef: () => "TWISTO",
		getVehicleRef: (vehicle) => vehicle?.id,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "caen",
	computeDelayMs: 10_000,
	sources,
};

export default configuration;
