import { LICENCE_OUVERTE_2 } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "interurbain-sud",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport-data-gouv-fr-resource-history-prod.cellar-c2.services.clever-cloud.com/83200/83200.20260707.131624.006772.zip",
		realtimeResourceHrefs: [
			"https://ctc.plateforme-2cloud.com/api/gtfsrt/2.0/tripupdates/CTC-2298-2048-0876/bin",
			"https://ctc.plateforme-2cloud.com/api/gtfsrt/2.0/vehiclepositions/CTC-2298-2048-0876/bin",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "VIA-STRADA",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "porto-vecchio",
		license: LICENCE_OUVERTE_2,
		...pysae("porto-vecchio"),
		getNetworkRef: () => "A-CITADINA",
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "corse",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
