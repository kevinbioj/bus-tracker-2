import { detachHubupServiceTrips } from "./shared/hubup.mjs";
import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2, ODBL } from "./shared/licenses.mjs";
import { zenbus } from "./shared/zenbus.mjs";

const oise = (provider) => ({
	staticResourceHref: `https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=${provider}&dataFormat=GTFS`,
	realtimeResourceHrefs: [
		`https://api.oisemob.cityway.fr/dataflow/vehicule-tc-tr/download?provider=${provider}&dataFormat=GTFS-RT`,
		`https://api.oisemob.cityway.fr/dataflow/horaire-tc-tr/download?provider=${provider}&dataFormat=GTFS-RT`,
	],
	excludeScheduled: true,
	mode: "NO-TU",
	getNetworkRef: () => "OISE",
	getOperatorRef: () => provider,
	getVehicleRef: (vehicle) => vehicle?.id.slice(3),
});

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "amiens",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/5bc8b7dc-0d4e-48e7-b2ec-eccfe3702c19",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/ametis-amiens-gtfs-rt-vehicle-position",
			"https://proxy.transport.data.gouv.fr/resource/ametis-amiens-gtfs-rt-trip-update",
		],
		excludeScheduled: true,
		mode: "VP-ONLY",
		getNetworkRef: () => "AMETIS",
	},
	{
		id: "arras",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/4ded8fb3-a38d-45c5-b4a7-a2f6ac17ba4f",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "ARTIS",
	},
	{
		id: "beauvais",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=COROLIS_URB&dataFormat=GTFS&dataProfil=OPENDATA",
		realtimeResourceHrefs: [
			"https://api.oisemob.cityway.fr/dataflow/vehicule-tc-tr/download?provider=COROLIS_URB&dataFormat=gtfs-rt",
			"https://api.oisemob.cityway.fr/dataflow/horaire-tc-tr/download?provider=COROLIS_URB&dataFormat=gtfs-rt",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "COROLIS",
		getVehicleRef: (vehicle) => vehicle?.id.slice(3),
	},
	{
		id: "boulogne",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://s3.eu-west-1.amazonaws.com/files.orchestra.ratpdev.com/networks/boulogne/exports/medias.zip",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/marineo-boulonnais-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			{
				href: "https://proxy.transport.data.gouv.fr/resource/marineo-boulonnais-gtfs-rt-alerts?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
				pollMs: 120_000,
			},
		],
		getNetworkRef: () => "MARINEO",
		getDestination: lastServedStopName,
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "calais",
		...zenbus("sitac-calais-rt"),
		mode: "VP-ONLY",
		getNetworkRef: () => "SITAC",
	},
	{
		id: "clermont",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=LEBUS&dataFormat=GTFS&dataProfil=OPENDATA",
		realtimeResourceHrefs: [
			"https://api.oisemob.cityway.fr/dataflow/horaire-tc-tr/download?provider=LEBUS&dataFormat=gtfs-rt",
			"https://api.oisemob.cityway.fr/dataflow/vehicule-tc-tr/download?provider=LEBUS&dataFormat=gtfs-rt",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "CLERMONT-60",
	},
	{
		id: "coeur-flandres",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs-rt.infra-hubup.fr/hopbus/current/revision/gtfs",
		realtimeResourceHrefs: ["https://gtfs-rt.infra-hubup.fr/hopbus/realtime"],
		gtfsOptions: {
			filterTrips: (trip) => {
				if (trip.direction === 2) trip.direction = 1;
				return true;
			},
			importAllStops: true,
		},
		mode: "NO-TU",
		mapVehiclePosition: detachHubupServiceTrips,
		getNetworkRef: () => "HOP-BUS",
		getVehicleRef: (vehicle) => vehicle?.label,
	},
	{
		id: "compiegne",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=TIC_URB&dataFormat=GTFS&dataProfil=OPENDATA",
		realtimeResourceHrefs: [
			"https://api.oisemob.cityway.fr/dataflow/vehicule-tc-tr/download?provider=TIC_URB&dataFormat=gtfs-rt",
			"https://api.oisemob.cityway.fr/dataflow/horaire-tc-tr/download?provider=TIC_URB&dataFormat=gtfs-rt",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "TIC",
		getVehicleRef: (vehicle) => vehicle?.id.slice(3),
	},
	{
		id: "compiegne-int",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=TIC_INT&dataFormat=GTFS&dataProfil=OPENDATA",
		realtimeResourceHrefs: [
			"https://api.oisemob.cityway.fr/dataflow/vehicule-tc-tr/download?provider=TIC_INT&dataFormat=gtfs-rt",
			"https://api.oisemob.cityway.fr/dataflow/horaire-tc-tr/download?provider=TIC_INT&dataFormat=gtfs-rt",
		],
		mode: "NO-TU",
		getNetworkRef: () => "TIC",
		getVehicleRef: (vehicle) => vehicle?.id.slice(3),
	},
	{
		id: "creil",
		license: LICENCE_OUVERTE_2,
		staticResourceHref:
			"https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=AXO&dataFormat=GTFS&dataProfil=OPENDATA",
		realtimeResourceHrefs: [
			"https://api.oisemob.cityway.fr/dataflow/horaire-tc-tr/download?provider=AXO&dataFormat=gtfs-rt",
			"https://api.oisemob.cityway.fr/dataflow/vehicule-tc-tr/download?provider=AXO&dataFormat=gtfs-rt",
		],
		excludeScheduled: true,
		mode: "NO-TU",
		getNetworkRef: () => "AXO",
		getVehicleRef: (vehicle) => vehicle?.id.slice(3),
	},
	{
		id: "douai",
		license: ODBL,
		staticResourceHref: "https://www.data.gouv.fr/fr/datasets/r/99cf5e2f-87c2-4ff1-bc0d-32f04cc213ab",
		realtimeResourceHrefs: [],
		getNetworkRef: () => "EVEOLE",
	},
	{
		id: "dunkerque",
		license: ODBL,
		staticResourceHref: "https://gtfs.bus-tracker.fr/dunkerque.zip",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/dunkerque/"],
		excludeScheduled: true,
		getNetworkRef: () => "DKBUS",
	},
	{
		id: "lens-bethune",
		license: ODBL,
		staticResourceHref: "https://chouette.enroute.mobi/api/v1/datas/opendata/gtfs.zip",
		realtimeResourceHrefs: ["https://ara-api.enroute.mobi/tadao_production/gtfs"],
		mode: "NO-TU",
		getNetworkRef: () => "TADAO",
	},
	{
		id: "oise-trio1",
		license: LICENCE_OUVERTE_2,
		...oise("TRIO1"),
	},
	{
		id: "oise-ko2",
		license: LICENCE_OUVERTE_2,
		...oise("KO2"),
	},
	{
		id: "oise-trio3",
		license: LICENCE_OUVERTE_2,
		...oise("TRIO3"),
	},
	{
		id: "oise-rio4",
		license: LICENCE_OUVERTE_2,
		...oise("RIO4"),
	},
	{
		id: "saint-omer",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://www.data.gouv.fr/api/1/datasets/r/a490d239-942a-4206-bed5-cef5a2007bcd",
		realtimeResourceHrefs: [
			"https://proxy.transport.data.gouv.fr/resource/mouveo-saint-omer-gtfs-rt-vehicle-position?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
			"https://proxy.transport.data.gouv.fr/resource/mouveo-saint-omer-gtfs-rt-trip-update?token=KZL1tb49w8EZODCIq8b3RpI8DKoUB6iV27Cfw_KBoWY",
		],
		mode: "NO-TU",
		getNetworkRef: () => "SAINT-OMER",
		getVehicleRef: (vehicle) => vehicle?.id,
		mapLineRef: (lineRef) => (lineRef.includes("geo") ? lineRef.split("_")[0] : lineRef),
	},
	{
		id: "tohm",
		staticResourceHref:
			"https://api.oisemob.cityway.fr/dataflow/offre-tc/download?provider=TOHM&dataFormat=GTFS&dataProfil=OPENDATA",
		realtimeResourceHrefs: [
			"https://api.oisemob.cityway.fr/dataflow/vehicule-tc-tr/download?provider=TOHM&dataFormat=gtfs-rt",
			"https://api.oisemob.cityway.fr/dataflow/horaire-tc-tr/download?provider=TOHM&dataFormat=gtfs-rt",
		],
		mode: "NO-TU",
		getNetworkRef: () => "TOHM",
		getVehicleRef: (vehicle) => vehicle?.id.replace("KOI", ""),
	},
	{
		id: "valenciennes",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/valenciennes.zip",
		realtimeResourceHrefs: ["https://ara-api.enroute.mobi/transvilles/gtfs"],
		gtfsOptions: { computeShapeDistTraveled: "always" },
		mode: "NO-TU",
		getNetworkRef: () => "VALENCIENNES",
		mapVehiclePosition: (vehicle) => {
			if (typeof vehicle.stopId === "string") {
				vehicle.stopId = vehicle.stopId.split(":")[3];
			}

			if (typeof vehicle.trip?.tripId === "string") {
				vehicle.trip.tripId = vehicle.trip.tripId.split(":")[3];
			}

			if (typeof vehicle.trip?.routeId === "string") {
				vehicle.trip.routeId = vehicle.trip.routeId.split(":")[3];
			}

			return vehicle;
		},
		mapTripUpdate: (tripUpdate) => {
			if (Array.isArray(tripUpdate.stopTimeUpdate)) {
				for (const stopTimeUpdate of tripUpdate.stopTimeUpdate) {
					if (typeof stopTimeUpdate.stopId === "string") {
						stopTimeUpdate.stopId = stopTimeUpdate.stopId.split(":")[3];
					}
				}
			}

			if (typeof tripUpdate.trip.tripId === "string") {
				tripUpdate.trip.tripId = tripUpdate.trip.tripId.split(":")[3];
			}

			if (typeof tripUpdate.trip.routeId === "string") {
				tripUpdate.trip.routeId = tripUpdate.trip.routeId.split(":")[3];
			}

			return tripUpdate;
		},
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "hdf",
	computeDelayMs: 30_000,
	sources,
};

export default configuration;
