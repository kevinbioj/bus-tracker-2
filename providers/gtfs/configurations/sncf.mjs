import { XMLParser } from "fast-xml-parser";
import { lastServedStopName } from "./shared/journey.mjs";
import { ODBL } from "./shared/licenses.mjs";

export const GTFS_RT_TRIP_UPDATES_URL = "https://proxy.transport.data.gouv.fr/resource/sncf-gtfs-rt-trip-updates";
export const SIRI_LITE_ESTIMATED_TIMETABLE_URL =
	"https://proxy.transport.data.gouv.fr/resource/sncf-siri-lite-estimated-timetable";
export const SIRI_LITE_REFRESH_INTERVAL_MS = 60_000;

const parser = new XMLParser({
	htmlEntities: true,
	removeNSPrefix: true,
});

export let siriLiteJourneysByTrainNumber = new Map();

let siriLiteRefreshInProgress = false;

export function asArray(value) {
	if (value === undefined || value === null) return [];
	return Array.isArray(value) ? value : [value];
}

export function normalizeSncfStopRef(stopRef) {
	const serializedStopRef = String(stopRef);

	if (serializedStopRef.startsWith("FR:ScheduledStopPoint::")) {
		return serializedStopRef.slice("FR:ScheduledStopPoint::".length);
	}

	if (serializedStopRef.startsWith("SNCF:StopPoint:")) {
		return serializedStopRef.slice("SNCF:StopPoint:".length);
	}

	return serializedStopRef.split(":").at(-1);
}

export function getSiriLiteEstimatedVehicleJourneys(payload) {
	return asArray(payload.Siri?.ServiceDelivery).flatMap((serviceDelivery) =>
		asArray(serviceDelivery.EstimatedTimetableDelivery).flatMap((delivery) =>
			asArray(delivery.EstimatedJourneyVersionFrame).flatMap((frame) => asArray(frame.EstimatedVehicleJourney)),
		),
	);
}

export function getSiriLiteTrainNumbers(journey) {
	return asArray(journey.TrainNumbers?.TrainNumberRef)
		.map((trainNumber) => String(trainNumber))
		.filter((trainNumber) => trainNumber.length > 0);
}

export function getSiriLiteCalls(journey) {
	return [...asArray(journey.RecordedCalls?.RecordedCall), ...asArray(journey.EstimatedCalls?.EstimatedCall)].sort(
		(a, b) => Number(a.Order ?? 0) - Number(b.Order ?? 0),
	);
}

export function createSiriLiteJourneyMap(payload) {
	const journeysByTrainNumber = new Map();

	for (const journey of getSiriLiteEstimatedVehicleJourneys(payload)) {
		for (const trainNumber of getSiriLiteTrainNumbers(journey)) {
			journeysByTrainNumber.set(trainNumber, journey);
		}
	}

	return journeysByTrainNumber;
}

function getTrainNumberFromVehicleJourney(vehicleJourney) {
	return vehicleJourney.vehicleRef?.match(/:Vehicle:(.+)$/)?.[1];
}

/**
 * Voies d'une course SIRI Lite, par arrêt normalisé. `preferDeparture` fait primer la voie de départ
 * sur celle d'arrivée lorsqu'elles diffèrent : c'est elle qui compte sur un tableau des départs.
 */
export function getSiriLitePlatformsByStopRef(siriLiteJourney, { preferDeparture = false } = {}) {
	const platformsByStopRef = new Map();

	for (const call of getSiriLiteCalls(siriLiteJourney)) {
		const platformName = preferDeparture
			? (call.DeparturePlatformName ?? call.ArrivalPlatformName)
			: (call.ArrivalPlatformName ?? call.DeparturePlatformName);
		if (call.StopPointRef === undefined || platformName === undefined) continue;

		const stopRef = normalizeSncfStopRef(call.StopPointRef);
		if (stopRef === undefined || platformsByStopRef.has(stopRef)) continue;

		platformsByStopRef.set(stopRef, String(platformName));
	}

	return platformsByStopRef;
}

export function enrichSncfJourneyWithSiriLitePlatforms(vehicleJourney, siriLiteJourney) {
	if (vehicleJourney.calls === undefined) return;

	const platformsByStopRef = getSiriLitePlatformsByStopRef(siriLiteJourney);

	for (const call of vehicleJourney.calls) {
		const platformName = platformsByStopRef.get(normalizeSncfStopRef(call.stopRef));
		if (platformName !== undefined && platformName.length > 0) {
			call.platformName = platformName;
		}
	}
}

/**
 * Pendant de {@link enrichSncfJourneyWithSiriLitePlatformsByTrainNumber} pour le tableau des prochains
 * passages : le GTFS SNCF ne porte aucune voie, le flux SIRI Lite les donne par numéro de train — le
 * `trip_headsign`, comme pour `getVehicleRef`.
 */
export function enrichSncfStopDepartureWithSiriLitePlatform(
	departure,
	journey,
	journeysByTrainNumber = siriLiteJourneysByTrainNumber,
) {
	const trainNumber = journey.trip.headsign;
	if (trainNumber === undefined) return departure;

	const siriLiteJourney = journeysByTrainNumber.get(trainNumber);
	if (siriLiteJourney === undefined) return departure;

	const platformName = getSiriLitePlatformsByStopRef(siriLiteJourney, { preferDeparture: true }).get(
		normalizeSncfStopRef(departure.stopRef),
	);
	return platformName !== undefined && platformName.length > 0 ? { ...departure, platformName } : departure;
}

export function enrichSncfJourneyWithSiriLitePlatformsByTrainNumber(vehicleJourney) {
	const trainNumber = getTrainNumberFromVehicleJourney(vehicleJourney);
	if (trainNumber === undefined) return true;

	const siriLiteJourney = siriLiteJourneysByTrainNumber.get(trainNumber);
	if (siriLiteJourney === undefined) return true;

	enrichSncfJourneyWithSiriLitePlatforms(vehicleJourney, siriLiteJourney);
	return true;
}

export async function refreshSiriLiteJourneys() {
	if (siriLiteRefreshInProgress) return;

	siriLiteRefreshInProgress = true;
	try {
		const response = await fetch(SIRI_LITE_ESTIMATED_TIMETABLE_URL, {
			signal: AbortSignal.timeout(15_000),
		});

		if (!response.ok) {
			throw new Error(`Failed to download SNCF SIRI Lite feed (status ${response.status}).`);
		}

		const contentType = response.headers.get("content-type") ?? "";
		if (!contentType.includes("xml")) {
			throw new Error(`SNCF SIRI Lite feed returned '${contentType}' instead of XML.`);
		}

		siriLiteJourneysByTrainNumber = createSiriLiteJourneyMap(parser.parse(await response.text()));
	} catch (error) {
		console.error("Failed to refresh SNCF SIRI Lite journeys.", error);
	} finally {
		siriLiteRefreshInProgress = false;
	}
}

function startSiriLiteJourneyPolling() {
	refreshSiriLiteJourneys();
	setInterval(refreshSiriLiteJourneys, SIRI_LITE_REFRESH_INTERVAL_MS);
}

if (process.env.NODE_ENV !== "test") {
	startSiriLiteJourneyPolling();
}

let internalIdToTripIds = new Map();

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "sncf",
		license: ODBL,
		staticResourceHref: "https://1.gtfs.download/sncf/sncf.zip",
		realtimeResourceHrefs: [
			GTFS_RT_TRIP_UPDATES_URL,
			{ href: "https://proxy.transport.data.gouv.fr/resource/sncf-gtfs-rt-service-alerts", pollMs: 120_000 },
		],
		excludeScheduled: true,
		gtfsOptions: {
			filterTrips: (trip) => {
				// Doublons Normandie
				if (
					trip.route.id === "FR:Line::468ae350-abdc-4193-8de6-62521e916759::BUS:" ||
					trip.route.id === "FR:Line::468ae350-abdc-4193-8de6-62521e916759:" ||
					trip.route.id === "OCESN-87444372-87693325:BUS:"
				) {
					// 111 Trouville-Deauville <> Honfleur
					return false;
				}

				if (
					trip.route.id === "FR:Line::75b8e6bc-5b7a-4ea6-96ba-d2ae6b4d0c47::BUS:" ||
					trip.route.id === "OCESN-87693325-87413013:BUS:" ||
					trip.route.id === "OCESN-87413013-87693325:BUS:" ||
					trip.route.id === "OCESN-87693325-87444372:BUS:"
				) {
					// 122 Le Havre <> Honfleur
					return false;
				}

				if (
					trip.route.id === "FR:Line::2605eb39-8779-45db-9cd8-ee1564cf4744:" ||
					trip.route.id === "FR:Line::2605eb39-8779-45db-9cd8-ee1564cf4744::BUS:"
				) {
					// 305
					return false;
				}

				return true;
			},
			postLoad: (resource) => {
				for (const [oldTripId, trip] of Array.from(resource.trips)) {
					const newTripId = oldTripId.slice(0, oldTripId.lastIndexOf(":"));
					trip.id = newTripId;
					resource.trips.delete(oldTripId);
					resource.trips.set(newTripId, trip);
				}

				internalIdToTripIds = Map.groupBy(resource.trips.keys(), (key) => key.slice(0, key.indexOf("F") + 1));
			},
			ignoreBlocks: true,
		},
		getAheadTime: () => 10 * 60,
		getNetworkRef: (journey) =>
			journey?.trip.route.agency.id === "22" ? "SOLEA" : `SNCF-${journey?.trip.route.agency.id ?? "UKN"}`,
		getVehicleRef: (_, journey) => journey?.trip.headsign,
		hasRealVehicles: false,
		stopArrivals: true,
		getDestination: lastServedStopName,
		mapStopRef: (stopRef) => {
			if (stopRef.startsWith("StopArea:OCE")) {
				return stopRef.slice("StopArea:OCE".length);
			}

			return stopRef.split("-")[1];
		},
		mapAlert: (alert) => {
			alert.informedEntity =
				alert.informedEntity?.flatMap((entity) => {
					if (typeof entity.trip?.tripId !== "string") {
						return [];
					}

					const tripIds = internalIdToTripIds.get(entity.trip.tripId);
					if (tripIds === undefined) {
						return [];
					}

					return tripIds.map((tripId) => ({ trip: { tripId } }));
				}) ?? [];

			return alert;
		},
		mapTripUpdate: (tripUpdate) => {
			tripUpdate.trip.tripId = tripUpdate.trip.tripId.slice(0, tripUpdate.trip.tripId.lastIndexOf(":"));
			return tripUpdate;
		},
		isValidJourney: enrichSncfJourneyWithSiriLitePlatformsByTrainNumber,
		mapStopDeparture: enrichSncfStopDepartureWithSiriLitePlatform,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "sncf",
	computeDelayMs: 15_000,
	sources,
};

export default configuration;
