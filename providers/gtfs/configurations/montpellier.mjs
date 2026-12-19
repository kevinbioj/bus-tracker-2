import { ODBL } from "./shared/licenses.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "montpellier",
		license: ODBL,
		staticResourceHref: "https://gtfs.bus-tracker.fr/tam.zip",
		realtimeResourceHrefs: [
			{ href: "https://gtfsproxy.e-tam.fr/COMMON/TripUpdate.pb", pollMs: 30_000 },
			"https://gtfsproxy.e-tam.fr/COMMON/VehiclePosition.pb",
			{ href: "https://gtfsproxy.e-tam.fr/COMMON/Alert.pb", pollMs: 120_000 },
		],
		mode: "NO-TU",
		addedTripShapeMatching: true,
		getNetworkRef: () => "TAM",
		mapLineRef: (lineRef) => lineRef.replace(/^S_/, ""),
		mapTripUpdate: (tripUpdate) => {
			const unsuffixedTramTrip = tripUpdate.trip.tripId.match(/^U_(\d+)-\w+-T\d+-\d+-\d{6}$/);
			if (unsuffixedTramTrip !== null) {
				tripUpdate.trip.tripId = `${tripUpdate.trip.tripId}-${unsuffixedTramTrip[1]}`;
			}
			return tripUpdate;
		},
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "montpellier",
	computeDelayMs: 10_000,
	sources,
};

export default configuration;
