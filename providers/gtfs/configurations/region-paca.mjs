import { detachHubupServiceTrips } from "./shared/hubup.mjs";
import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2, ODBL } from "./shared/licenses.mjs";
import { pysae } from "./shared/pysae.mjs";
import { netexLineRef } from "./shared/refs.mjs";
import { zenbus } from "./shared/zenbus.mjs";

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "avignon",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://api.maas-fr.cityway.fr/dataflow/offre-tc/download?provider=ORIZO&dataFormat=GTFS",
		realtimeResourceHrefs: [
			"https://api.maas-fr.cityway.fr/dataflow/vehicule-tc-tr/download?provider=ORIZO&dataFormat=GTFS-RT",
			"https://api.maas-fr.cityway.fr/dataflow/horaire-tc-tr/download?provider=ORIZO&dataFormat=GTFS-RT",
		],
		mode: "NO-TU",
		getNetworkRef: () => "ORIZO",
	},
	{
		id: "briancon",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/3ee23301-f454-4175-ba53-4734c30d5245",
		realtimeResourceHrefs: [],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "BRIANCON",
	},
	{
		id: "cannes",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/47bc8088-6c72-43ad-a959-a5bbdd1aa14f",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/palmbus-cannes-gtfs-rt-vehicle-position",
			"https://proxy.transport.data.gouv.fr/resource/palmbus-cannes-gtfs-rt-trip-update",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "PALMBUS",
	},
	{
		id: "cavaillon",
		license: LICENCE_OUVERTE_2,
		...pysae("cavaillon"),
		getNetworkRef: () => "CAVAILLON",
		mapLineRef: netexLineRef,
	},
	{
		id: "coeur-var",
		license: LICENCE_OUVERTE_2,
		...pysae("lr-coeurduvar"),
		excludeScheduled: false,
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "COEUR-VAR",
	},
	{
		id: "digne-les-bains",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/0d9ebca0-d18e-44ad-ab95-d89e8a72d781",
		realtimeResourceHrefs: [],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "DIGNE-LES-BAINS",
		getDestination: lastServedStopName,
	},
	{
		id: "draguignan",
		license: LICENCE_OUVERTE_2,
		...pysae("draguignan"),
		getNetworkRef: () => "DRAGUIGNAN",
	},
	{
		id: "durance-luberon-verdon",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.datasud.fr/fr/dataset/datasets/3941/resource/5123/download/",
		realtimeResourceHrefs: [],
		gtfsOptions: { computeShapeDistTraveled: "always", filterTrips: (trip) => !trip.route.name.startsWith("PMR") },
		getNetworkRef: () => "DURANCE-LUBERON-VERDON",
	},
	{
		id: "esterel",
		license: LICENCE_OUVERTE_2,
		...pysae("agglobus-cavem"),
		excludeScheduled: false,
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "ESTEREL",
	},
	{
		id: "gap",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs-rt.infra-hubup.fr/cagtd/current/gtfs",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/cagtd/realtime"],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		mode: "NO-TU",
		mapVehiclePosition: detachHubupServiceTrips,
		getNetworkRef: () => "GAP",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "mende",
		license: ODBL,
		...zenbus("MAX"),
		excludeScheduled: false,
		getNetworkRef: () => "MENDE",
	},
	{
		id: "menton",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/72609821-2459-47fb-a63b-3dbbc0d96c92",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/zest-menton-riviera-gtfs-rt-trip-update",
			"https://proxy.transport.data.gouv.fr/resource/zest-menton-riviera-gtfs-rt-vehicle-position",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		mapVehiclePosition: (vehicle) => {
			vehicle.vehicle.id = vehicle.vehicle.label;
			return vehicle;
		},
		getNetworkRef: () => "ZESTBUS",
	},
	{
		id: "nice",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://chouette.enroute.mobi/api/v1/datas/OpendataRLA/gtfs.zip",
		realtimeResourceHrefs: [
			"https://ara-api.enroute.mobi/rla/gtfs/trip-updates",
			"https://ara-api.enroute.mobi/rla/gtfs/vehicle-positions",
		],
		mode: "NO-TU",
		getNetworkRef: () => "LIGNES-AZUR",
	},
	{
		id: "nimes",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://transport-data-gouv-fr-resource-history-prod.cellar-c2.services.clever-cloud.com/82911/82911.20260915.041545.105896.zip",
		realtimeResourceHrefs: [
			"https://gtfs.bus-tracker.fr/gtfs-rt/tango/trip-updates",
			"https://gtfs.bus-tracker.fr/gtfs-rt/tango/vehicle-positions",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "TANGO",
	},
	{
		id: "pays-ecrins",
		license: LICENCE_OUVERTE_2,
		...pysae("pays-des-ecrins"),
		getNetworkRef: () => "PAYS-ECRINS",
	},
	{
		id: "serre-poncon",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/00729dab-d14a-4412-90f3-1985738bd1e4",
		realtimeResourceHrefs: [],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "SERRE-PONCON",
	},
	{
		id: "toulon",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/rd-toulon/exports/gtfs-complet.zip",
		realtimeResourceHrefs: [
			"https://feed-rdtpm-toulon.ratpdev.com/VehiclePosition/GTFS-RT",
			"https://feed-rdtpm-toulon.ratpdev.com/TripUpdate/GTFS-RT",
			{ href: "https://notify.ratpdev.com/api/networks/RD%20TPM/alerts/gtfsrt", pollMs: 120_000 },
		],
		mode: "NO-TU",
		excludeScheduled: true,
		getNetworkRef: () => "MISTRAL",
		getVehicleRef: (vehicleDescriptor) => vehicleDescriptor?.label?.padStart(3, "0"),
		getDestination: (journey) => journey?.trip.headsign,
	},
	{
		id: "toulon-telepherique",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/9bba0b17-2863-4ee1-a38a-c7a445f820d1",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "MISTRAL",
	},
	{
		id: "transdev-trsi",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/transdev-trsi.zip",
		realtimeResourceHrefs: ["https://www.data.gouv.fr/api/1/datasets/r/74db080b-3d7c-4f30-8811-b344e79f4092"],
		hasRealVehicles: false,
		stopArrivals: true,
		getNetworkRef: () => "SNCF-15",
		getVehicleRef: (_, journey) => journey?.trip.id.split("@")[0],
		getDestination: lastServedStopName,
		mapLineRef: (lineRef) => `TRSI_${lineRef}`,
		mapTripUpdate: (tripUpdate) => {
			tripUpdate.vehicle = undefined;
			return tripUpdate;
		},
	},
	{
		id: "zou-proximite",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.datasud.fr/fr/dataset/datasets/3745/resource/5016/download/",
		realtimeResourceHrefs: [
			"https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_trips_ZOU_proximite.pb",
			{ href: "https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_SA_ZOU_proximite.pb", pollMs: 120_000 },
		],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		getNetworkRef: () => "ZOU",
		mapLineRef: (lineRef) => lineRef.replace("ZOP:", ""),
	},
	{
		id: "zou-express",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.datasud.fr/fr/dataset/datasets/3743/resource/5153/download/",
		realtimeResourceHrefs: [
			"https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_trips_ZOU_express.pb",
			{ href: "https://proxy-data.zou.maregionsud.fr/GTFS-RT/GTFS-RT_SA_ZOU_express.pb", pollMs: 120_000 },
		],
		gtfsOptions: { computeShapeDistTraveled: "always", filterTrips: (trip) => trip.route.agency.id === "EXP" },
		getNetworkRef: () => "ZOU",
		mapLineRef: (lineRef) => lineRef.replace("ZOE:", ""),
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "paca",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
