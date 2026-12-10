import { detachHubupServiceTrips } from "./shared/hubup.mjs";
import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2, ODBL } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";
import { zenbus } from "./shared/zenbus.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "airbus-nantes",
		...pysae("airbus-nantes"),
		getNetworkRef: () => "AIRBUS-NTE",
	},
	{
		id: "airbus-st-nazaire",
		...pysae("airbus-st-nazaire"),
		getNetworkRef: () => "AIRBUS-SNR",
	},
	{
		id: "aleop",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://donnees.paysdelaloire.fr/data/pdl.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/aleop-pdl-gtfs-rt-trip-update",
			"https://proxy.transport.data.gouv.fr/resource/aleop-pdl-gtfs-rt-vehicle-position",
			{ href: "https://proxy.transport.data.gouv.fr/resource/aleop-pdl-gtfs-rt-alerts", pollMs: 120_000 },
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: (journey) => journey?.trip?.route.agency.id.replace("_", "-") ?? "ALEOP",
		getVehicleRef: (descriptor) => {
			const label = descriptor?.label;

			// We filter out shitness
			if (label === undefined) return;
			if (label.includes("→") || label.includes(">")) return;
			if (/\d/.exec(label) === null) return;

			// Some (same) parc numbers are used by different operators in the same network 🤦
			// so we use licensePlate which should always be here, but still label if not
			if (+label >= 217 && +label <= 226 && +label !== 224) return descriptor.licensePlate ?? descriptor.label;

			// 5 vehicles are identified by their number or by their license plate depending on the Moon's phase
			const normalizedLicensePlate = (
				descriptor.licensePlate === undefined || (+descriptor.licensePlate >= 1 && +descriptor.licensePlate <= 5)
					? descriptor.label
					: descriptor.licensePlate
			).replace(/[- ]/g, "");
			if (
				normalizedLicensePlate !== undefined &&
				["DJ328QV", "DJ359QV", "DJ384QV", "DJ394QV", "EF694KE"].includes(normalizedLicensePlate)
			) {
				return normalizedLicensePlate;
			}

			return label;
		},
		getDestination: (journey) => journey?.trip.headsign?.replace("→", ">"),
	},
	{
		id: "angers",
		license: ODBL,
		staticResourceHref: "https://chouette.enroute.mobi/api/v1/datas/Irigo/gtfs.zip",
		realtimeResourceHrefs: [
			"https://ara-api.enroute.mobi/irigo/gtfs/trip-updates",
			"https://ara-api.enroute.mobi/irigo/gtfs/vehicle-positions",
			{ href: "https://notify.ratpdev.com/api/networks/RD%20ANGERS/alerts/gtfsrt", pollMs: 120_000 },
		],
		mode: "NO-TU",
		excludeScheduled: true,
		gtfsOptions: {
			filterTrips: (trip) =>
				[
					"01",
					"02",
					"03",
					"04",
					"05",
					"06",
					"07",
					"08",
					"09",
					"10",
					"11",
					"12",
					"20",
					"21",
					"22",
					"23",
					"24",
					"25",
					"A",
					"B",
					"C",
					"NavM",
					"Tbus",
				].includes(trip.route.id),
		},
		mapVehiclePosition: (vehicle) => (Number.isNaN(+vehicle.vehicle.id) ? undefined : vehicle),
		getNetworkRef: () => "IRIGO",
	},
	{
		id: "angers-sub",
		...pysae("irigo"),
		getNetworkRef: () => "IRIGO",
		getVehicleRef: (descriptor) => {
			if (Number.isNaN(+descriptor?.label?.trim())) return undefined;
			return +descriptor?.label?.trim();
		},
	},
	{
		id: "brevibus",
		license: ODBL,
		...pysae("brevibus"),
		getNetworkRef: () => "BREVIBUS",
	},
	{
		id: "cbus",
		staticResourceHref: "https://gtfs-rt.infra-hubup.fr/cbus/current/revision/gtfs",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/cbus/realtime"],
		mode: "NO-TU",
		excludeScheduled: true,
		mapVehiclePosition: detachHubupServiceTrips,
		getNetworkRef: () => "CBUS",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "cholet",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://app.mecatran.com/utw/ws/gtfsfeed/static/choletbus?apiKey=0b0f0b6035007b7f1243311973401c294e6a0143",
		realtimeResourceHrefs: [
			"https://app.mecatran.com/utw/ws/gtfsfeed/realtime/choletbus?apiKey=0b0f0b6035007b7f1243311973401c294e6a0143",
			{
				href: "https://app.mecatran.com/utw/ws/gtfsfeed/alerts/choletbus?apiKey=0b0f0b6035007b7f1243311973401c294e6a0143",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "CHOLETBUS",
	},
	{
		id: "fontelys",
		...pysae("sovetours-navettes-fontelys"),
		getNetworkRef: () => "FONTELYS",
	},
	{
		id: "guerande",
		license: ODBL,
		staticResourceHref:
			"https://transport.data.gouv.fr/resources/83762/download?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/lila-presquile-cap-atlantique-gtfs-rt?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		mode: "NO-TU",
		getNetworkRef: () => "GUERANDE-ATLANTIQUE",
	},
	{
		id: "heoh",
		...pysae("heoh"),
		getNetworkRef: () => "HEOH",
	},
	{
		id: "illygo",
		license: ODBL,
		...pysae("illygo"),
		getNetworkRef: () => "ILLYGO",
	},
	{
		id: "laval",
		license: ODBL,
		staticResourceHref:
			"https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/rd-laval/exports/pan.zip",
		realtimeResourceHrefs: ["https://notify.ratpdev.com/api/networks/RD%20LAVAL/alerts/gtfsrt"],
		getNetworkRef: () => "LAVAL",
	},
	{
		id: "maybus",
		license: ODBL,
		...zenbus("maybus"),
		getNetworkRef: () => "MAYBUS",
	},
	{
		id: "pornic-agglo",
		...pysae("navettes_pornicagglo"),
		getNetworkRef: () => "PORNIC-AGGLO",
	},
	{
		id: "reso",
		license: ODBL,
		staticResourceHref: "https://gtfs-rt.infra-hubup.fr/reso/current/revision/gtfs",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/reso/realtime"],
		mode: "NO-TU",
		excludeScheduled: true,
		mapVehiclePosition: detachHubupServiceTrips,
		getNetworkRef: () => "RESO",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "roche-sur-yon",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs-rt.infra-hubup.fr/impulsyon/current/revision/gtfs",
		realtimeResourceHrefs: [
			"https://gtfs-rt.infra-hubup.fr/impulsyon/realtime",
			{ href: "https://proxy.transport.data.gouv.fr/resource/la-roche-sur-yon-ct-gtfs-rt-alerts", pollMs: 120_000 },
		],
		mode: "NO-TU",
		mapVehiclePosition: detachHubupServiceTrips,
		getNetworkRef: () => "IMPULSYON",
		getVehicleRef: (vehicle) => vehicle?.label,
		getDestination: lastServedStopName,
	},
	{
		id: "saint-nazaire",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://app.mecatran.com/utw/ws/gtfsfeed/static/stran-merge?apiKey=2e6071036d276153761f0c090b4a45420e047612&type=gtfs_stran",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "SAINT-NAZAIRE",
	},
	{
		id: "saumur",
		license: ODBL,
		staticResourceHref: "https://mobi-iti-pdl.okina.fr/static/mobiiti_saumur_val_de_loire/gtfs_imported-id_saumur.zip",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "OGALO",
		getDestination: (journey) => journey?.calls.at(-1)?.stop.name,
	},
	{
		id: "yole",
		license: LICENCE_OUVERTE_2,
		...pysae("challans"),
		getNetworkRef: () => "YOLE",
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "pdl",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
