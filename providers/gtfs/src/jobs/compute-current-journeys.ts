import {
	type LinePath,
	toCancelledPathRef,
	toRoutePathRef,
	toServiceBlockId,
	toServiceJourneyId,
	toServiceJourneyRef,
	toVehicleRef,
	toVehicleTrackingId,
	type VehicleJourney,
} from "@bus-tracker/contracts";
import { match, P } from "ts-pattern";
import { createPlainDate, getEpochMsFromSecs } from "../cache/temporal-cache.js";
import { downloadGtfsRt } from "../download/download-gtfs-rt.js";
import { createBlockLayoverResolver } from "../model/block-layovers.js";
import { type Gtfs, getJourneyKey } from "../model/gtfs.js";
import type { TripDescriptor, TripUpdate, VehicleDescriptor, VehiclePosition } from "../model/gtfs-rt.js";
import type { Journey, JourneyCall } from "../model/journey.js";
import { type RealtimeResources, resolveShape } from "../model/realtime-lookup.js";
import type { Route } from "../model/route.js";
import type { Shape } from "../model/shape.js";
import { DEFAULT_TRIP_UPDATE_TTL_MS, type Source, type SourceOptions } from "../model/source.js";
import { StopArea } from "../model/stop-area.js";
import type { Trip } from "../model/trip.js";
import { getWheelchairAccessible } from "../model/wheelchair-accessible.js";
import { createDeadline, type Deadline, DeadlineExceededError } from "../utils/deadline.js";
import { fastFormatISO, formatCallTime, getTimeZoneOffsetMs } from "../utils/format-call-time.js";
import { isValidCoordinates } from "../utils/group-by-proximity.js";
import { parseGtfsTime } from "../utils/gtfs-time.js";
import { guessStartDate } from "../utils/guess-start-date.js";
import { advanceBearingTrack, type BearingTrack, inferBearing } from "../utils/infer-bearing.js";
import { toJourneyDirection } from "../utils/journey-direction.js";
import { scatterOverlappingPositions } from "../utils/scatter-overlapping-positions.js";
import { stackStoppedPositions } from "../utils/stack-stopped-positions.js";
import { createStopWatch } from "../utils/stop-watch.js";
import {
	createCallsFromTripUpdate,
	DEFAULT_MAX_STOP_TIME_DELTA_SECONDS,
	findAddedTripShapeMatchWithFallback,
	guessPositionFromCalls,
	MAX_ADDED_TRIP_STOP_TIME_UPDATES,
	type TripShapeMatchCandidate,
} from "./added-trip-shape-matching.js";
import { indexTripModifications } from "./apply-trip-modifications.js";

/**
 * Durée pendant laquelle une course ayant reçu une position GPS est considérée comme encore suivie
 * en GPS en aval. Calquée sur la rétention des positions GPS du store serveur.
 */
const VEHICLE_POSITION_RETENTION_MS = 10 * 60 * 1000;

const SHAPE_SNAP_DISTANCE_M = 20;

/**
 * Projette un arrêt interne sur le contrat publié.
 *
 * `aimedTime`/`expectedTime` portent l'heure de *départ* — sauf au terminus, qui n'a pas de départ
 * et expose donc son arrivée. Les heures d'arrivée ne sont publiées séparément que lorsqu'elles
 * diffèrent du départ, c'est-à-dire quand le véhicule stationne à l'arrêt : le client peut alors
 * afficher « arrivée → départ ».
 */
function serializeCall(
	call: JourneyCall,
	isLast: boolean,
	source: Source,
	networkRef: string,
	timeZone: string,
	temporaryCall?: { relocated: boolean },
): NonNullable<VehicleJourney["calls"]>[number] {
	const stopId = (call.assignedStop ?? call.stop).id;
	const aimedTimeMs = isLast ? call.aimedArrivalTime : call.aimedDepartureTime;
	const expectedTimeMs = isLast ? call.expectedArrivalTime : call.expectedDepartureTime;

	// Au terminus l'arrivée *est* déjà l'heure publiée : la republier serait redondant.
	const hasDwellTime =
		!isLast &&
		(call.aimedArrivalTime !== call.aimedDepartureTime || call.expectedArrivalTime !== call.expectedDepartureTime);

	return {
		aimedTime: formatCallTime(aimedTimeMs, call.stop.timeZone, timeZone),
		expectedTime:
			expectedTimeMs !== undefined ? formatCallTime(expectedTimeMs, call.stop.timeZone, timeZone) : undefined,
		aimedArrivalTime: hasDwellTime ? formatCallTime(call.aimedArrivalTime, call.stop.timeZone, timeZone) : undefined,
		expectedArrivalTime:
			hasDwellTime && call.expectedArrivalTime !== undefined
				? formatCallTime(call.expectedArrivalTime, call.stop.timeZone, timeZone)
				: undefined,
		// Le quai désigné par le temps réel : c'est à son tableau que la course doit apparaître.
		stopRef: source.stopRefOf(networkRef, stopId),
		stopName: call.stop.name,
		stopOrder: call.sequence,
		distanceTraveled: call.distanceTraveled,
		latitude: call.stop.latitude,
		longitude: call.stop.longitude,
		platformName: call.platform,
		callStatus: call.status,
		temporary: temporaryCall !== undefined ? true : undefined,
		relocated: temporaryCall?.relocated === true ? true : undefined,
		flags: call.flags,
	};
}

/**
 * Rejet rapide via les bornes précalculées, sans matérialiser le tableau calls : la plupart des
 * courses de la journée ne sont pas encore parties ou sont déjà arrivées.
 */
const isOutsidePublicationWindow = (journey: Journey, atMs: number, aheadTime: number, graceMs: number) =>
	atMs + aheadTime * 1000 < journey.firstCallArrivalMs || atMs - graceMs > journey.lastCallDepartureMs;

const getCalls = (
	journey: Journey,
	at: Temporal.Instant,
	getAheadTime?: (journey: Journey) => number,
	/** Fenêtre pendant laquelle une course dont le terminus vient d'être franchi reste publiable. */
	graceMs = 0,
) => {
	const aheadTime = getAheadTime?.(journey) ?? 0;
	const atMs = at.epochMilliseconds;

	if (isOutsidePublicationWindow(journey, atMs, aheadTime, graceMs)) return;

	const firstCall = journey.calls[0];
	if (
		firstCall === undefined ||
		atMs + aheadTime * 1000 < (firstCall.expectedArrivalTime ?? firstCall.aimedArrivalTime)
	)
		return;

	const lastCall = journey.calls[journey.calls.length - 1];
	if (lastCall === undefined || atMs - graceMs > (lastCall.expectedDepartureTime ?? lastCall.aimedDepartureTime))
		return;

	const getCallTime = (call: JourneyCall, index: number) =>
		index === journey.calls.length - 1
			? (call.expectedArrivalTime ?? call.aimedArrivalTime)
			: (call.expectedDepartureTime ?? call.aimedDepartureTime);

	// Un arrêt ultérieur desservi en temps réel implique que tous les arrêts précédents l'ont été aussi,
	// même si leur heure théorique est encore dans le futur.
	const lastPassedIndex = journey.calls.findLastIndex((call, index) => atMs >= getCallTime(call, index));

	const firstCandidateIndex = lastPassedIndex + 1;
	if (firstCandidateIndex >= journey.calls.length) {
		// Tous les arrêts sont desservis : le terminus est atteint. La course est publiée une
		// dernière fois — guessPosition ancre alors sa position au terminus — si l'arrivée a eu lieu
		// depuis le dernier cycle, sans quoi elle disparaîtrait de la carte avant d'y être arrivée.
		// Le test est strict : au cycle suivant `atMs - graceMs` a dépassé l'arrivée, donc une seule
		// publication de grâce a lieu.
		if (atMs - graceMs >= (lastCall.expectedArrivalTime ?? lastCall.aimedArrivalTime)) return;
		return [lastCall];
	}

	// Parmi les arrêts restants, le monitoredCall est celui dont l'heure est la plus petite.
	// Cela gère le cas d'une course en avance où un arrêt tardif (temps réel) a une heure
	// antérieure à l'heure théorique d'un arrêt précédent : afficher l'arrêt 2 à 13:12 puis
	// l'arrêt 3 à 13:11 serait incohérent, donc on commence directement à l'arrêt 3.
	let monitoredCallIndex = firstCandidateIndex;
	let minCallTime = getCallTime(journey.calls[firstCandidateIndex]!, firstCandidateIndex);
	for (let i = firstCandidateIndex + 1; i < journey.calls.length; i++) {
		const t = getCallTime(journey.calls[i]!, i);
		if (t < minCallTime) {
			minCallTime = t;
			monitoredCallIndex = i;
		}
	}

	return journey.calls.slice(monitoredCallIndex);
};

/**
 * Arrêts restant à desservir d'après la position remontée par le flux. Une séquence périmée par une
 * déviation ({@link Journey.hasStaleSequences}) ferait reculer la desserte publiée d'autant d'arrêts
 * que la déviation en a inséré avant le véhicule : l'identifiant d'arrêt prend alors le relais.
 *
 * Une position qui ne désigne aucun arrêt de la course retombe sur la déduction par les horaires,
 * plutôt que de tronquer la desserte au mauvais endroit.
 */
const getCallsFromVehiclePosition = (journey: Journey, vehiclePosition: VehiclePosition, at: Temporal.Instant) => {
	const useStopId = journey.hasStaleSequences(vehiclePosition.trip);

	const index =
		!useStopId && vehiclePosition.currentStopSequence !== undefined
			? journey.calls.findIndex((call) => call.sequence >= vehiclePosition.currentStopSequence!)
			: vehiclePosition.stopId !== undefined
				? journey.calls.findIndex(
						// La position peut désigner le quai que le temps réel a substitué à l'arrêt théorique.
						(call) => call.stop.id === vehiclePosition.stopId || call.assignedStop?.id === vehiclePosition.stopId,
					)
				: -1;

	return index !== -1 ? journey.calls.slice(index) : getCalls(journey, at, () => Number.POSITIVE_INFINITY);
};

/**
 * Courses supplémentaires. `ADDED` est déprécié au profit de `NEW`, qui seul garantit un parcours
 * complet : les deux restent traités, mais pas avec la même confiance (voir la collecte plus bas).
 */
const isAddedTrip = (tripDescriptor: TripDescriptor) =>
	tripDescriptor.scheduleRelationship === "ADDED" || tripDescriptor.scheduleRelationship === "NEW";

/** `DELETED` est un `CANCELED` que le producteur demande de ne pas montrer : ne rien publier suffit. */
const isCanceledTrip = (tripDescriptor: TripDescriptor) =>
	tripDescriptor.scheduleRelationship === "CANCELED" || tripDescriptor.scheduleRelationship === "DELETED";

const getTripFromDescriptor = (gtfs: Gtfs, tripDescriptor: TripDescriptor, allowTripGuessing?: boolean) => {
	// Course déviée : le descripteur a tous ses autres champs vides (spec), la course d'origine est
	// désignée par la modification elle-même.
	if (tripDescriptor.modifiedTrip !== undefined) {
		return gtfs.trips.get(tripDescriptor.modifiedTrip.affectedTripId);
	}

	if (tripDescriptor.tripId === undefined) return;

	const trip = gtfs.trips.get(tripDescriptor.tripId);
	if (trip !== undefined) {
		if (tripDescriptor.routeId !== undefined && trip.route.id !== tripDescriptor.routeId) return;
		if (tripDescriptor.directionId !== undefined && trip.direction !== tripDescriptor.directionId) return;
		return trip;
	}

	if (
		allowTripGuessing &&
		tripDescriptor.routeId !== undefined &&
		tripDescriptor.startDate !== undefined &&
		tripDescriptor.startTime !== undefined &&
		gtfs.routes.has(tripDescriptor.routeId)
	) {
		const startDate = createPlainDate(tripDescriptor.startDate);
		const startSecs = parseGtfsTime(tripDescriptor.startTime);
		const timeZone = gtfs.routes.get(tripDescriptor.routeId)!.agency.timeZone;

		if (getEpochMsFromSecs(startDate, startSecs, timeZone) - Date.now() >= 30 * 60 * 1000) return;

		return getRouteTrips(gtfs, tripDescriptor.routeId).find(
			(trip) =>
				trip.direction === (tripDescriptor.directionId ?? 0) &&
				trip.service.runsOn(startDate) &&
				trip.stopTimeCount > 0 &&
				trip.firstArrivalSecs === startSecs,
		);
	}

	return trip;
};

const tripsByRoute = new WeakMap<Gtfs, Map<string, Trip[]>>();

function getRouteTrips(gtfs: Gtfs, routeId: string) {
	let index = tripsByRoute.get(gtfs);
	if (index === undefined) {
		index = new Map();
		for (const trip of gtfs.trips.values()) {
			let trips = index.get(trip.route.id);
			if (trips === undefined) {
				trips = [];
				index.set(trip.route.id, trips);
			}
			trips.push(trip);
		}
		tripsByRoute.set(gtfs, index);
	}
	return index.get(routeId) ?? [];
}

const getOrCreateRealtimeJourney = (
	gtfs: Gtfs,
	trip: NonNullable<ReturnType<typeof getTripFromDescriptor>>,
	startDate: Temporal.PlainDate,
) => {
	const journeyKey = getJourneyKey(startDate, trip.id);
	let journey = gtfs.journeys.get(journeyKey);
	if (journey === undefined) {
		journey = trip.getScheduledJourney(startDate, true);
		journey.createdFromRealtime = true;
		gtfs.journeys.set(journeyKey, journey);
	}
	return journey;
};

const getStartDateFromTripDescriptor = (
	trip: NonNullable<ReturnType<typeof getTripFromDescriptor>>,
	tripDescriptor: TripDescriptor,
	updatedAt: Temporal.Instant,
) => {
	const startDate = tripDescriptor.modifiedTrip?.startDate ?? tripDescriptor.startDate;
	return startDate !== undefined
		? Temporal.PlainDate.from(startDate)
		: guessStartDate(trip.firstArrivalSecs, updatedAt.toZonedDateTimeISO(trip.route.agency.timeZone));
};

const getAddedTripStartDate = (gtfs: Gtfs, tripUpdate: TripUpdate, calls: JourneyCall[]) => {
	const declaredStartDate = tripUpdate.tripProperties?.startDate ?? tripUpdate.trip.startDate;
	if (declaredStartDate !== undefined) return Temporal.PlainDate.from(declaredStartDate);
	if (tripUpdate.trip.routeId === undefined) return;

	const route = gtfs.routes.get(tripUpdate.trip.routeId);
	const firstCall = calls[0];
	if (route === undefined || firstCall === undefined) return;

	return Temporal.Instant.fromEpochMilliseconds(firstCall.aimedArrivalTime)
		.toZonedDateTimeISO(route.agency.timeZone)
		.toPlainDate();
};

const getActiveAddedCalls = (calls: JourneyCall[], at: Temporal.Instant, aheadTime = 0) => {
	const atMs = at.epochMilliseconds;
	const firstCall = calls[0];
	const lastCall = calls[calls.length - 1];
	if (firstCall === undefined || lastCall === undefined) return;
	if (atMs + aheadTime * 1000 < firstCall.aimedArrivalTime) return;
	if (atMs > lastCall.aimedDepartureTime) return;

	const lastPassedIndex = calls.findLastIndex((call, index) => {
		const callTime = index === calls.length - 1 ? call.aimedArrivalTime : call.aimedDepartureTime;
		return atMs >= callTime;
	});

	return calls.slice(Math.min(lastPassedIndex + 1, calls.length - 1));
};

const hasReachedAddedTerminus = (calls: JourneyCall[], atMs: number) => {
	const lastCall = calls[calls.length - 1];
	return lastCall !== undefined && atMs >= lastCall.aimedArrivalTime;
};

const getPositionFromLastPassedAddedCall = (calls: JourneyCall[], at: Temporal.Instant, timeZone: string) => {
	const atMs = at.epochMilliseconds;
	const lastPassedIndex = calls.findLastIndex((call, index) => {
		const callTime = index === calls.length - 1 ? call.aimedArrivalTime : call.aimedDepartureTime;
		return atMs >= callTime;
	});
	const call = calls[Math.max(0, lastPassedIndex)];
	if (call === undefined) return;

	return {
		latitude: call.stop.latitude,
		longitude: call.stop.longitude,
		atStop: true,
		type: "COMPUTED" as const,
		recordedAt: at.toZonedDateTimeISO(call.stop.timeZone ?? timeZone).toString({ timeZoneName: "never" }),
	};
};

const getScheduledTripShapeCandidates = (
	gtfs: Gtfs,
	tripUpdate: TripUpdate,
	addedCalls: JourneyCall[],
	startDate: Temporal.PlainDate,
) => {
	const routeId = tripUpdate.trip.routeId;
	if (routeId === undefined || addedCalls.length === 0) return [];

	let earliestMs = Number.POSITIVE_INFINITY;
	let latestMs = Number.NEGATIVE_INFINITY;
	for (const call of addedCalls) {
		const timeMs = call.expectedArrivalTime ?? call.aimedArrivalTime;
		if (timeMs < earliestMs) earliestMs = timeMs;
		if (timeMs > latestMs) latestMs = timeMs;
	}
	const toleranceMs = DEFAULT_MAX_STOP_TIME_DELTA_SECONDS * 1000;

	const candidates: TripShapeMatchCandidate[] = [];

	for (const trip of getRouteTrips(gtfs, routeId)) {
		if (trip.shape === undefined) continue;

		const timeZone = trip.route.agency.timeZone;
		if (getEpochMsFromSecs(startDate, trip.firstArrivalSecs, timeZone) > earliestMs + toleranceMs) continue;
		if (getEpochMsFromSecs(startDate, trip.lastArrivalSecs, timeZone) < latestMs - toleranceMs) continue;

		const journey = trip.getScheduledJourney(startDate);
		if (journey === undefined) continue;

		candidates.push({
			date: startDate,
			trip,
			calls: journey.calls,
		});
	}

	return candidates;
};

/**
 * Rassemble ce qu'il faut pour publier une course que le GTFS statique ne connaît pas.
 *
 * Le tracé est cherché dans cet ordre : celui que le producteur déclare, puis celui d'une course
 * théorique de la même ligne dont la desserte coïncide. Sans tracé, seules les courses `NEW` sont
 * retenues d'office : la spec leur impose de décrire leur parcours complet, ce qu'elle ne garantit
 * pas des courses `ADDED`, dépréciées, qu'une source doit donc explicitement réclamer.
 */
function collectAddedTrip(
	gtfs: Gtfs,
	options: SourceOptions,
	tripUpdate: TripUpdate,
	resources: RealtimeResources,
	canceledTripCandidates: TripShapeMatchCandidate[],
	addedTrips: AddedTripPublication[],
) {
	const calls = createCallsFromTripUpdate(gtfs, tripUpdate, resources);
	// Un arrêt unique ne décrit aucun trajet : même exigence que pour une course théorique.
	if (calls === undefined || calls.length < 2) return;

	const startDate = getAddedTripStartDate(gtfs, tripUpdate, calls);
	if (startDate === undefined) return;

	const declaredShape = resolveShape(gtfs, resources, tripUpdate.tripProperties?.shapeId);
	if (declaredShape !== undefined) {
		const distances = declaredShape.projectStopsInOrder(calls.map((call) => call.stop));
		for (let index = 0; index < calls.length; index++) {
			calls[index]!.distanceTraveled = distances[index];
		}
		addedTrips.push({ tripUpdate, calls, startDate, shape: declaredShape });
		return;
	}

	if (options.addedTripShapeMatching === true) {
		const match = findAddedTripShapeMatchWithFallback(
			tripUpdate,
			calls,
			startDate,
			canceledTripCandidates,
			getScheduledTripShapeCandidates(gtfs, tripUpdate, calls, startDate),
		);

		if (match !== undefined) {
			addedTrips.push({
				tripUpdate,
				calls: match.calls,
				startDate,
				shape: match.candidate.trip.shape,
				candidate: match.candidate,
			});
			return;
		}
	}

	if (tripUpdate.trip.scheduleRelationship === "NEW" || options.addedTripShapeMatching === true) {
		addedTrips.push({ tripUpdate, calls, startDate });
	}
}

function getCurrentCallHeadsign(calls: JourneyCall[], at: Temporal.Instant): string | undefined {
	let headsign: string | undefined;
	const nowMs = at.epochMilliseconds;

	for (const call of calls) {
		if (call.status === "SKIPPED") continue;

		const departureTime = call.expectedDepartureTime ?? call.aimedDepartureTime;

		if (departureTime > nowMs) break;

		if (call.headsign) {
			headsign = call.headsign;
		}
	}

	return headsign;
}

/**
 * Ce que les trois chemins de publication (position GPS, course supplémentaire, course théorique ou
 * temps réel) partagent pour bâtir une course publiée : sa ligne, son véhicule, ses tracés, et le
 * dernier mot laissé à la configuration.
 */
function createPublication(source: Source, paths: Map<string, Shape | LinePath>) {
	const { options } = source;

	return {
		line(networkRef: string, route: Route | undefined, routeId: string | undefined): VehicleJourney["line"] {
			if (route !== undefined) {
				return {
					ref: source.lineRefOf(networkRef, route.id),
					number: route.name,
					type: route.type,
					color: route.color,
					textColor: route.textColor,
				};
			}
			if (routeId === undefined) return undefined;
			return { ref: source.lineRefOf(networkRef, routeId), number: routeId, type: "UNKNOWN" };
		},

		vehicleRef(networkRef: string, operatorRef: string | undefined, vehicle?: VehicleDescriptor, journey?: Journey) {
			const number =
				options.getVehicleRef !== undefined ? options.getVehicleRef(vehicle, journey) : (vehicle?.label ?? vehicle?.id);
			return number !== undefined ? toVehicleRef(networkRef, operatorRef, number) : undefined;
		},

		pathRef(networkRef: string, shape: Shape | undefined) {
			if (shape === undefined || options.disableRoutePaths) return undefined;
			const ref = toRoutePathRef(networkRef, source.id, shape.id);
			if (!paths.has(ref)) paths.set(ref, shape);
			return ref;
		},

		/**
		 * Portions de tracé qu'une course déviée n'emprunte plus. Une même déviation en abandonne de
		 * différentes pour chacune des courses qu'elle vise : la référence porte la course et sa date, et
		 * son contenu est réécrit à chaque cycle pour en propager les révisions.
		 */
		cancelledPathRef(networkRef: string, journey: Journey | undefined) {
			if (journey === undefined || options.disableRoutePaths) return undefined;

			const cancelledPath = journey.cancelledPath;
			if (cancelledPath === undefined) return undefined;

			const ref = toCancelledPathRef(networkRef, source.id, journey.trip.id, journey.date.toString());
			paths.set(ref, cancelledPath);
			return ref;
		},

		accepts(vehicleJourney: VehicleJourney) {
			return options.isValidJourney?.(vehicleJourney) ?? true;
		},
	};
}

/** Une course supplémentaire en attente de publication, une fois son tracé résolu (ou non). */
type AddedTripPublication = {
	tripUpdate: TripUpdate;
	calls: JourneyCall[];
	startDate: Temporal.PlainDate;
	/** Tracé suivi : déclaré par le flux, ou emprunté à la course théorique appariée. */
	shape?: Shape;
	/** Course théorique appariée, dont la course supplémentaire emprunte ligne et libellés. */
	candidate?: TripShapeMatchCandidate;
};

/** Résultat d'un cycle de calcul : les courses à publier et les tracés auxquels elles renvoient. */
type ComputeResult = {
	journeys: VehicleJourney[];
	paths: Record<string, Shape | LinePath>;
	withdrawnJourneyIds: string[];
};

export async function computeVehicleJourneys(
	source: Source,
	deadline: Deadline = createDeadline(Number.POSITIVE_INFINITY),
): Promise<ComputeResult> {
	if (source.gtfs === undefined) return { journeys: [], paths: {}, withdrawnJourneyIds: [] };

	const now = Temporal.Now.instant();
	const nowMs = now.epochMilliseconds;
	const watch = createStopWatch();

	try {
		await deadline.pause();

		const {
			tripUpdates: downloadedTripUpdates,
			vehiclePositions,
			tripModifications,
			alerts,
			resources,
			failedFeedCount,
		} = await downloadGtfsRt(source, deadline);
		const downloadTime = watch.step();

		const nonCommercialTripUpdates = new Map<string, TripUpdate>();
		const isNonCommercialTripUpdate = source.options.isNonCommercialTripUpdate;
		const tripUpdates =
			isNonCommercialTripUpdate === undefined
				? downloadedTripUpdates
				: downloadedTripUpdates.filter((tripUpdate) => {
						if (!isNonCommercialTripUpdate(tripUpdate)) return true;
						if (tripUpdate.vehicle?.id !== undefined) nonCommercialTripUpdates.set(tripUpdate.vehicle.id, tripUpdate);
						return false;
					});

		// Sous la même réserve d'un cycle complet que les déviations : un flux en échec ne vide pas
		// l'info trafic déjà connue.
		if (failedFeedCount === 0 || alerts.length > 0) {
			source.serviceAlerts = alerts;
		}

		const activeJourneys = new Map<string, VehicleJourney>();
		const paths = new Map<string, Shape | LinePath>();
		const publication = createPublication(source, paths);
		// Tracé sur lequel chaque position calculée a été placée, pour la mise en file des véhicules à l'arrêt.
		const positionShapes = new WeakMap<VehicleJourney, Shape>();
		const handledJourneys = new Set<Journey>();
		const handledBlockIds = new Set<string>();
		const canceledJourneyKeys = new Set<string>();
		const computedJourneyPublications = new Map<string, string>();
		const bearingTracks = new Map<string, BearingTrack>();
		const canceledTripCandidates: TripShapeMatchCandidate[] = [];
		const addedTrips: AddedTripPublication[] = [];
		const tripUpdateTtlMs = source.options.tripUpdateTtlMs ?? DEFAULT_TRIP_UPDATE_TTL_MS;

		// Les déviations sont appliquées avant tout : elles redéfinissent la desserte de la course, à
		// laquelle les TripUpdate viendront ensuite rattacher leurs horaires.
		const seenModifiedJourneyKeys = new Set<string>();
		if (tripModifications.length > 0) {
			for (const [journeyKey, plan] of indexTripModifications(source.gtfs, tripModifications, resources, nowMs)) {
				if (deadline.due()) await deadline.pause();
				const trip = source.gtfs.trips.get(plan.tripId);
				if (trip === undefined) continue;

				let journey = source.gtfs.journeys.get(journeyKey);
				if (journey === undefined) {
					journey = trip.getScheduledJourney(plan.date, true);
					source.gtfs.journeys.set(journeyKey, journey);
				}

				journey.applyModifications(plan);
				source.modifiedJourneyKeys.add(journeyKey);
				seenModifiedJourneyKeys.add(journeyKey);
			}
		}

		// Une déviation disparue du flux a été levée : la desserte théorique reprend ses droits dès ce
		// cycle, sous la seule réserve qu'il soit complet.
		if (failedFeedCount === 0) {
			for (const journeyKey of source.modifiedJourneyKeys) {
				if (seenModifiedJourneyKeys.has(journeyKey)) continue;

				source.gtfs.journeys.get(journeyKey)?.clearModifications();
				source.modifiedJourneyKeys.delete(journeyKey);
			}
		}

		source.realtimeStopAreas = collectRealtimeStopAreas(source);

		let oversizedAddedTripCount = 0;
		if (tripUpdates.length > 0) {
			for (const tripUpdate of tripUpdates) {
				if (deadline.due()) await deadline.pause();
				const updatedAt = Temporal.Instant.fromEpochMilliseconds(tripUpdate.timestamp * 1000);

				const trip = getTripFromDescriptor(source.gtfs, tripUpdate.trip, source.options.allowTripGuessing);
				if (trip === undefined) continue;

				const startDate = getStartDateFromTripDescriptor(trip, tripUpdate.trip, updatedAt);

				if (isCanceledTrip(tripUpdate.trip)) {
					canceledJourneyKeys.add(getJourneyKey(startDate, trip.id));
					if (source.options.addedTripShapeMatching === true && trip.shape !== undefined) {
						canceledTripCandidates.push({
							date: startDate,
							trip,
							calls: trip.getScheduledJourney(startDate, true).calls,
						});
					}
				}
			}

			for (const tripUpdate of tripUpdates) {
				if (deadline.due()) await deadline.pause();
				const updatedAt = Temporal.Instant.fromEpochMilliseconds(tripUpdate.timestamp * 1000);

				const trip = getTripFromDescriptor(source.gtfs, tripUpdate.trip, source.options.allowTripGuessing);
				if (trip === undefined) {
					if (isAddedTrip(tripUpdate.trip)) {
						if ((tripUpdate.stopTimeUpdate?.length ?? 0) > MAX_ADDED_TRIP_STOP_TIME_UPDATES) {
							oversizedAddedTripCount += 1;
							continue;
						}
						collectAddedTrip(source.gtfs, source.options, tripUpdate, resources, canceledTripCandidates, addedTrips);
					}
					continue;
				}

				if (isCanceledTrip(tripUpdate.trip)) {
					continue;
				}

				if (trip.stopTimeCount < 2) continue;
				const startDate = getStartDateFromTripDescriptor(trip, tripUpdate.trip, updatedAt);
				if (canceledJourneyKeys.has(getJourneyKey(startDate, trip.id))) continue;

				const journey = getOrCreateRealtimeJourney(source.gtfs, trip, startDate);
				journey.updateJourney(
					source.gtfs,
					tripUpdate.stopTimeUpdate ?? [],
					source.options.appendTripUpdateInformation,
					journey.hasStaleSequences(tripUpdate.trip),
				);
				journey.setVehicleDescriptor(tripUpdate.vehicle, tripUpdate.timestamp * 1000);
				journey.setTripDescriptor(tripUpdate.trip, tripUpdate.timestamp * 1000);
				journey.lastTripUpdateAtMs = nowMs;
			}
		}

		if (oversizedAddedTripCount > 0) {
			source.log.warn(
				`Ignored ${oversizedAddedTripCount} added trips with more than ${MAX_ADDED_TRIP_STOP_TIME_UPDATES} stop time updates`,
			);
		}

		// Un cycle où un flux n'a pas répondu ne prouve pas qu'une suppression a été levée : les
		// précédentes sont conservées jusqu'au prochain cycle complet.
		source.canceledJourneyKeys =
			failedFeedCount === 0 ? canceledJourneyKeys : new Set([...source.canceledJourneyKeys, ...canceledJourneyKeys]);

		// Un flux GTFS-RT est un instantané complet : une course qui en a disparu n'a plus
		// d'information temps réel. Sans cette expiration, ses arrêts supprimés le resteraient
		// jusqu'à la fin de la course, faute d'un updateJourney pour les rétablir — c'est le seul
		// recours quand le flux ne porte aucun horaire temps réel. Appliquée avant la publication
		// pour que le rétablissement prenne effet dès ce cycle. Les cycles où un flux n'a pas
		// répondu sont ignorés : l'absence d'une course n'y prouve rien.
		if (failedFeedCount === 0) {
			for (const journey of source.gtfs.journeys.values()) {
				if (deadline.due()) await deadline.pause();
				journey.expireStaleRealtime(nowMs, tripUpdateTtlMs);
			}
		}

		const maxVehiclePositionAgeMs = source.options.maxVehiclePositionAgeMs;

		const activeTripUpdatesByTripId = new Map<string, TripUpdate>();
		for (const tripUpdate of tripUpdates) {
			const tripId = tripUpdate.trip.tripId;
			if (tripId === undefined || isCanceledTrip(tripUpdate.trip) || activeTripUpdatesByTripId.has(tripId)) continue;
			activeTripUpdatesByTripId.set(tripId, tripUpdate);
		}

		for (const downloadedVehiclePosition of vehiclePositions) {
			if (deadline.due()) await deadline.pause();
			const nonCommercialTripUpdate = nonCommercialTripUpdates.get(downloadedVehiclePosition.vehicle.id);
			const vehiclePosition: VehiclePosition =
				nonCommercialTripUpdate !== undefined
					? { ...downloadedVehiclePosition, trip: undefined }
					: downloadedVehiclePosition;
			// 👏 https://transport.data.gouv.fr/resources/81925
			if (vehiclePosition.position === undefined) continue;
			if (!isValidCoordinates(vehiclePosition.position)) continue;

			// Position figée : le terminal embarqué a cessé d'émettre alors que la course reste ouverte
			// dans le flux. Un timestamp nul signale un producteur qui n'en fournit aucun (même pas dans
			// l'en-tête du flux) : rien ne permet alors de juger de la fraîcheur.
			const isStalePosition =
				maxVehiclePositionAgeMs !== undefined &&
				vehiclePosition.timestamp > 0 &&
				nowMs - vehiclePosition.timestamp * 1000 >= maxVehiclePositionAgeMs;

			let journey: Journey | undefined;

			const updatedAt = Temporal.Instant.fromEpochMilliseconds(vehiclePosition.timestamp * 1000);

			if (vehiclePosition.trip !== undefined) {
				const trip = getTripFromDescriptor(source.gtfs, vehiclePosition.trip, source.options.allowTripGuessing);
				if (trip !== undefined) {
					const startDate =
						vehiclePosition.trip.startDate !== undefined
							? Temporal.PlainDate.from(vehiclePosition.trip.startDate)
							: trip.stopTimeCount > 0
								? guessStartDate(trip.firstArrivalSecs, updatedAt.toZonedDateTimeISO(trip.route.agency.timeZone))
								: Temporal.Now.plainDateISO();

					if (canceledJourneyKeys.has(getJourneyKey(startDate, trip.id))) continue;

					// La course n'est pas marquée comme suivie : elle retombe sur son traitement plus bas —
					// ou disparaît si la source ne le publie pas (`mode: "VP-ONLY"`, `excludeScheduled`).
					// Son temps réel part avec la position : le TripUpdate qui continue de dériver derrière
					// un terminal muet ne décrit plus la course, l'horaire théorique reprend la main.
					if (isStalePosition) {
						source.gtfs.journeys.get(getJourneyKey(startDate, trip.id))?.dropRealtime();
						continue;
					}

					journey = getOrCreateRealtimeJourney(source.gtfs, trip, startDate);

					const minutesSinceUpdate = (now.epochMilliseconds - updatedAt.epochMilliseconds) / 60000;
					if (minutesSinceUpdate >= 10) {
						const lastCall = journey.calls[journey.calls.length - 1]!;
						if (now.epochMilliseconds > (lastCall.expectedDepartureTime ?? lastCall.aimedDepartureTime)) {
							continue;
						}
					}
					handledJourneys.add(journey);
					journey.lastVehiclePositionAtMs = nowMs;
					if (journey.trip.block !== undefined) {
						handledBlockIds.add(journey.trip.block);
					}
				}
			}

			// Un véhicule sans course rattachée n'a rien qui prenne le relais : sa position figée est
			// simplement écartée.
			if (
				journey === undefined &&
				(isStalePosition || (now.epochMilliseconds - updatedAt.epochMilliseconds) / 60000 >= 5)
			)
				continue;

			const networkRef = source.options.getNetworkRef(journey, vehiclePosition.vehicle, vehiclePosition.trip);
			if (networkRef == null) continue;
			const operatorRef = source.options.getOperatorRef?.(journey, vehiclePosition.vehicle);

			// Course inconnue du GTFS statique : sa desserte n'est connue que de son TripUpdate.
			const unknownTripUpdate =
				journey === undefined && vehiclePosition.trip?.tripId !== undefined
					? activeTripUpdatesByTripId.get(vehiclePosition.trip.tripId)
					: undefined;
			const unknownTripCalls = createCallsFromTripUpdate(source.gtfs, unknownTripUpdate, resources);

			const calls =
				journey !== undefined
					? getCallsFromVehiclePosition(journey, vehiclePosition, now)
					: unknownTripCalls?.filter(({ aimedDepartureTime }) => now.epochMilliseconds < aimedDepartureTime);

			const temporaryCalls = journey?.findTemporaryCalls((stopId) => source.stopAreaIdOf(stopId));

			const key = toVehicleTrackingId(networkRef, operatorRef, vehiclePosition.vehicle.id);

			const timeZone = journey?.trip.route.agency.timeZone ?? "Europe/Paris";
			const offsetMs = getTimeZoneOffsetMs(timeZone, now.epochMilliseconds);

			const projection =
				source.options.snapVehiclePositionsToShape !== false
					? journey?.shape?.projectPosition(vehiclePosition.position.latitude, vehiclePosition.position.longitude)
					: undefined;
			const snappedPosition =
				projection !== undefined && projection.distance <= SHAPE_SNAP_DISTANCE_M ? projection : undefined;

			let bearing = snappedPosition?.bearing ?? vehiclePosition.position.bearing;
			if (vehiclePosition.position.bearing === undefined) {
				const track = advanceBearingTrack(source.bearingTracks.get(key), vehiclePosition.position);
				bearingTracks.set(key, track);
				bearing ??= inferBearing(vehiclePosition.position, journey?.shape, track);
			}

			const vehicleJourney: VehicleJourney = {
				id: key,
				line: publication.line(networkRef, journey?.trip.route, vehiclePosition.trip?.routeId),
				direction: toJourneyDirection(journey?.trip.direction ?? vehiclePosition.trip?.directionId),
				calls:
					journey !== undefined || calls !== undefined
						? (calls?.map((call, index) =>
								serializeCall(
									call,
									index === calls.length - 1,
									source,
									networkRef,
									timeZone,
									temporaryCalls?.get(call),
								),
							) ?? [])
						: undefined,
				destination:
					source.options.getDestination?.(journey, vehiclePosition.vehicle) ??
					(journey !== undefined ? getCurrentCallHeadsign(journey.calls, now) : undefined) ??
					journey?.trip.headsign ??
					// Sans course théorique, le terminus annoncé par le flux est la seule girouette connue.
					unknownTripUpdate?.tripProperties?.tripHeadsign ??
					nonCommercialTripUpdate?.tripProperties?.tripHeadsign ??
					(unknownTripCalls !== undefined ? getCurrentCallHeadsign(unknownTripCalls, now) : undefined) ??
					unknownTripCalls?.findLast((call) => call.status !== "SKIPPED")?.stop.name,
				missionCode: source.options.getMissionCode?.(journey, vehiclePosition.vehicle) ?? undefined,
				voitureNumber: source.options.getVoitureNumber?.(journey, vehiclePosition.vehicle) ?? undefined,
				wheelchairAccessible: getWheelchairAccessible(
					journey?.trip,
					vehiclePosition.vehicle,
					journey?.vehicleDescriptor,
				),
				bikesAllowed: journey?.trip.bikesAllowed,
				position: {
					latitude: snappedPosition?.latitude ?? vehiclePosition.position.latitude,
					longitude: snappedPosition?.longitude ?? vehiclePosition.position.longitude,
					bearing,
					atStop: vehiclePosition.currentStatus === "STOPPED_AT",
					type: "GPS",
					recordedAt: fastFormatISO(vehiclePosition.timestamp * 1000, offsetMs),
				},
				pathRef: publication.pathRef(networkRef, journey?.shape),
				cancelledPathRef: publication.cancelledPathRef(networkRef, journey),
				// Aucune course théorique appariée : les arrêts, s'il y en a, viennent du TripUpdate seul.
				isAdded: journey === undefined ? true : undefined,
				occupancy: match(vehiclePosition.occupancyStatus)
					.with(P.union("EMPTY", "MANY_SEATS_AVAILABLE"), () => "LOW" as const)
					.with(P.union("FEW_SEATS_AVAILABLE", "STANDING_ROOM_ONLY"), () => "MEDIUM" as const)
					.with(P.union("CRUSHED_STANDING_ROOM_ONLY", "FULL"), () => "HIGH" as const)
					.with(P.union("NOT_ACCEPTING_PASSENGERS", "NOT_BOARDABLE" as const), () => "NO_PASSENGERS" as const)
					.otherwise(() => undefined),
				journeyRef: journey !== undefined ? source.journeyRefOf(networkRef, journey.trip.id) : undefined,
				networkRef,
				operatorRef,
				vehicleRef: publication.vehicleRef(networkRef, operatorRef, vehiclePosition.vehicle, journey),
				serviceDate: journey?.date.toString(),
				updatedAt: updatedAt.toString(),
			};

			if (publication.accepts(vehicleJourney)) {
				activeJourneys.set(key, vehicleJourney);
			}
		}

		for (const [journeyKey, journey] of source.gtfs.journeys) {
			if (!journey.createdFromRealtime) continue;
			if (handledJourneys.has(journey)) continue;
			if (journey.lastTripUpdateAtMs !== undefined || journey.hasModifications()) continue;
			source.gtfs.journeys.delete(journeyKey);
		}

		if (source.options.mode !== "VP-ONLY" && source.options.mode !== "NO-TU") {
			const orderedAddedTrips = addedTrips.toSorted(
				(a, b) => Number(hasReachedAddedTerminus(a.calls, nowMs)) - Number(hasReachedAddedTerminus(b.calls, nowMs)),
			);

			for (const { tripUpdate, calls: addedCalls, startDate, shape, candidate } of orderedAddedTrips) {
				if (deadline.due()) await deadline.pause();
				const candidateJourney = candidate?.trip.getScheduledJourney(candidate.date, true);
				const vehicleDescriptor = tripUpdate.vehicle;
				const route =
					candidate?.trip.route ??
					(tripUpdate.trip.routeId !== undefined ? source.gtfs.routes.get(tripUpdate.trip.routeId) : undefined);

				const networkRef = source.options.getNetworkRef(candidateJourney, vehicleDescriptor, tripUpdate.trip);
				if (networkRef == null) continue;
				const operatorRef = source.options.getOperatorRef?.(candidateJourney, vehicleDescriptor);

				// `trip_properties.trip_id` nomme la course supplémentaire ; le descripteur ne porte que
				// l'identifiant technique qui la distingue dans le flux.
				const rawTripRef = tripUpdate.tripProperties?.tripId ?? tripUpdate.trip.tripId;
				const tripRef = rawTripRef !== undefined ? source.tripRefOf(rawTripRef) : undefined;

				const key =
					vehicleDescriptor !== undefined
						? toVehicleTrackingId(networkRef, operatorRef, vehicleDescriptor.id)
						: toServiceJourneyId(networkRef, operatorRef, tripRef ?? startDate.toString(), startDate.toString());

				if (activeJourneys.has(key)) continue;

				const calls = getActiveAddedCalls(addedCalls, now, source.options.getAheadTime?.(candidateJourney) ?? 0);
				if (calls === undefined || calls.length === 0) continue;

				const timeZone = route?.agency.timeZone ?? "Europe/Paris";

				// Sans tracé, la course ne peut être qu'ancrée à son dernier arrêt desservi : mieux vaut
				// un véhicule qui saute d'arrêt en arrêt qu'un véhicule placé à vue de nez.
				const position =
					shape !== undefined
						? guessPositionFromCalls(addedCalls, shape, now, timeZone)
						: getPositionFromLastPassedAddedCall(addedCalls, now, timeZone);
				if (position === undefined) continue;

				const vehicleJourney: VehicleJourney = {
					id: key,
					line: publication.line(networkRef, route, tripUpdate.trip.routeId),
					direction: toJourneyDirection(tripUpdate.trip.directionId ?? candidate?.trip.direction),
					destination:
						source.options.getDestination?.(candidateJourney, vehicleDescriptor) ??
						tripUpdate.tripProperties?.tripHeadsign ??
						getCurrentCallHeadsign(addedCalls, now) ??
						(candidateJourney !== undefined ? getCurrentCallHeadsign(candidateJourney.calls, now) : undefined) ??
						candidate?.trip.headsign,
					missionCode: source.options.getMissionCode?.(candidateJourney, vehicleDescriptor) ?? undefined,
					voitureNumber: source.options.getVoitureNumber?.(candidateJourney, vehicleDescriptor) ?? undefined,
					// La course candidate n'est qu'un rapprochement de tracé : seul le véhicule renseigne ici.
					wheelchairAccessible: getWheelchairAccessible(undefined, vehicleDescriptor),
					calls: calls.map((call, index) =>
						serializeCall(call, index === calls.length - 1, source, networkRef, timeZone),
					),
					position,
					pathRef: publication.pathRef(networkRef, shape),
					isAdded: true,
					journeyRef: tripRef !== undefined ? toServiceJourneyRef(networkRef, tripRef) : undefined,
					networkRef,
					operatorRef,
					vehicleRef: publication.vehicleRef(networkRef, operatorRef, vehicleDescriptor, candidateJourney),
					serviceDate: startDate.toString(),
					updatedAt: Temporal.Instant.fromEpochMilliseconds(tripUpdate.timestamp * 1000).toString(),
				};

				if (shape !== undefined) positionShapes.set(vehicleJourney, shape);

				if (publication.accepts(vehicleJourney)) {
					activeJourneys.set(key, vehicleJourney);
				}
			}
		}

		if (source.options.mode !== "VP-ONLY") {
			const nowStr = now.toString();
			const graceMs = source.getTerminusGraceMs(nowMs);
			// Publications finales des courses arrivées à leur terminus depuis le dernier cycle. Elles
			// sont différées car l'ordre d'itération de la Map n'est pas chronologique : itérées avant
			// la course suivante du même roulement, elles lui voleraient sa clé et la feraient
			// disparaître alors qu'elle est bien en service.
			const endedJourneys: {
				key: string;
				journeyKey: string;
				block: string | undefined;
				vehicleJourney: VehicleJourney;
			}[] = [];
			const awaitingJourneys: {
				key: string;
				journeyKey: string;
				journey: Journey;
				block: string;
				vehicleJourney: VehicleJourney;
			}[] = [];

			const gtfs = source.gtfs;
			const findBlockPredecessor = createBlockLayoverResolver(gtfs, nowMs, (date, trip) =>
				canceledJourneyKeys.has(getJourneyKey(date, trip.id)),
			);
			const awaitsBlockDeparture = (journey: Journey) => {
				const previousTrip = findBlockPredecessor(journey);
				if (previousTrip === undefined) return false;
				const lastVehiclePositionAtMs = gtfs.journeys.get(
					getJourneyKey(journey.date, previousTrip.id),
				)?.lastVehiclePositionAtMs;
				return (
					lastVehiclePositionAtMs === undefined || nowMs - lastVehiclePositionAtMs >= VEHICLE_POSITION_RETENTION_MS
				);
			};

			for (const [journeyKey, journey] of source.gtfs.journeys) {
				if (deadline.due()) await deadline.pause();
				if (handledJourneys.has(journey)) continue;
				if (canceledJourneyKeys.has(journeyKey)) continue;
				if (journey.trip.block !== undefined && handledBlockIds.has(journey.trip.block)) continue;
				// Avant tout le reste : réseau, clé et filtres de la configuration ne valent d'être calculés
				// que pour les courses en circulation, une poignée parmi celles de la journée.
				let awaitsDeparture = false;
				if (isOutsidePublicationWindow(journey, nowMs, source.options.getAheadTime?.(journey) ?? 0, graceMs)) {
					if (!awaitsBlockDeparture(journey)) continue;
					awaitsDeparture = true;
				}

				const vehicleDescriptor = journey.vehicleDescriptor;

				const networkRef = source.options.getNetworkRef(journey, vehicleDescriptor, journey.tripDescriptor);
				if (networkRef == null) continue;
				const operatorRef = source.options.getOperatorRef?.(journey, vehicleDescriptor);

				if (journey.hasRealtime()) {
					if (source.options.mode === "NO-TU") continue;
				} else {
					if (source.options.excludeScheduled === true) continue;
					if (typeof source.options.excludeScheduled === "function" && source.options.excludeScheduled?.(journey.trip))
						continue;
				}

				const serviceDate = journey.date.toString();
				const key =
					vehicleDescriptor !== undefined
						? toVehicleTrackingId(networkRef, operatorRef, vehicleDescriptor.id)
						: journey.trip.block !== undefined
							? toServiceBlockId(networkRef, operatorRef, journey.trip.block, serviceDate)
							: toServiceJourneyId(networkRef, operatorRef, source.tripRefOf(journey.trip.id), serviceDate);

				if (activeJourneys.has(key)) continue;

				const calls = getCalls(
					journey,
					now,
					awaitsDeparture ? () => Number.POSITIVE_INFINITY : source.options.getAheadTime,
					graceMs,
				);
				if (calls === undefined || calls.length === 0) continue;

				// getCalls renvoie toujours un suffixe des calls : son dernier élément est le terminus.
				const terminusCall = calls[calls.length - 1]!;
				const hasEnded = nowMs >= (terminusCall.expectedArrivalTime ?? terminusCall.aimedArrivalTime);

				// Une course suivie en GPS a déjà sa propre entrée dans le store aval (clé
				// VehicleTracking, conservée jusqu'à 10 min) : une publication de grâce sous une autre
				// clé la dupliquerait.
				if (
					hasEnded &&
					journey.lastVehiclePositionAtMs !== undefined &&
					nowMs - journey.lastVehiclePositionAtMs < VEHICLE_POSITION_RETENTION_MS
				)
					continue;

				// La publication de grâce ne fait que finaliser le marqueur existant. Si la clé a changé
				// depuis, c'est que le véhicule a quitté la course au terminus (le TripUpdate reste dans le
				// flux sans descripteur, cas de Tisséo) : il poursuit sous sa clé VehicleTracking, et
				// publier la course sous une nouvelle clé ferait apparaître un marqueur fantôme.
				if (hasEnded && journey.lastPublishedKey !== undefined && journey.lastPublishedKey !== key) continue;

				if (journey.trip.block !== undefined && !hasEnded && !awaitsDeparture) {
					handledBlockIds.add(journey.trip.block);
				}

				const timeZone = journey.trip.route.agency.timeZone;
				const temporaryCalls = journey.findTemporaryCalls((stopId) => source.stopAreaIdOf(stopId));

				const vehicleJourney: VehicleJourney = {
					id: key,
					line: publication.line(networkRef, journey.trip.route, undefined),
					direction: toJourneyDirection(journey.trip.direction),
					destination:
						source.options.getDestination?.(journey, vehicleDescriptor) ??
						getCurrentCallHeadsign(journey.calls, now) ??
						journey.trip.headsign,
					missionCode: source.options.getMissionCode?.(journey, vehicleDescriptor) ?? undefined,
					voitureNumber: source.options.getVoitureNumber?.(journey, vehicleDescriptor) ?? undefined,
					wheelchairAccessible: getWheelchairAccessible(journey.trip, vehicleDescriptor),
					bikesAllowed: journey.trip.bikesAllowed,
					calls: calls.map((call, index) =>
						serializeCall(call, index === calls.length - 1, source, networkRef, timeZone, temporaryCalls.get(call)),
					),
					position: journey.guessPosition(now),
					pathRef: publication.pathRef(networkRef, journey.shape),
					cancelledPathRef: publication.cancelledPathRef(networkRef, journey),
					journeyRef: source.journeyRefOf(networkRef, journey.trip.id),
					networkRef,
					operatorRef,
					vehicleRef: publication.vehicleRef(networkRef, operatorRef, vehicleDescriptor, journey),
					serviceDate,
					updatedAt: nowStr,
				};

				if (journey.shape !== undefined) positionShapes.set(vehicleJourney, journey.shape);

				if (publication.accepts(vehicleJourney)) {
					if (hasEnded) {
						endedJourneys.push({ key, journeyKey, block: journey.trip.block, vehicleJourney });
					} else if (awaitsDeparture) {
						awaitingJourneys.push({ key, journeyKey, journey, block: journey.trip.block!, vehicleJourney });
					} else {
						activeJourneys.set(key, vehicleJourney);
						computedJourneyPublications.set(key, journeyKey);
						journey.lastPublishedKey = key;
					}
				}
			}

			for (const { key, journeyKey, journey, block, vehicleJourney } of awaitingJourneys) {
				if (activeJourneys.has(key) || handledBlockIds.has(block)) continue;
				handledBlockIds.add(block);
				activeJourneys.set(key, vehicleJourney);
				computedJourneyPublications.set(key, journeyKey);
				journey.lastPublishedKey = key;
			}

			// Une course active occupe toujours la place en priorité sur une publication finale.
			for (const { key, journeyKey, block, vehicleJourney } of endedJourneys) {
				if (activeJourneys.has(key)) continue;
				if (block !== undefined) {
					if (handledBlockIds.has(block)) continue;
					handledBlockIds.add(block);
				}
				activeJourneys.set(key, vehicleJourney);
				computedJourneyPublications.set(key, journeyKey);
			}
		}

		const withdrawnJourneyIds: string[] = [];
		for (const [key, journeyKey] of source.computedJourneyPublications) {
			if (canceledJourneyKeys.has(journeyKey) && !activeJourneys.has(key)) withdrawnJourneyIds.push(key);
		}

		for (const journey of source.gtfs!.journeys.values()) {
			if (deadline.due()) await deadline.pause();
			journey.releaseUnmodifiedCalls(nowMs);
		}

		// Plusieurs courses calculées peuvent stationner au même arrêt : on les met en file sur leur
		// tracé pour qu'elles restent toutes visibles et sélectionnables sur la carte.
		const stackedCount = stackStoppedPositions(activeJourneys.values(), (vehicleJourney) =>
			positionShapes.get(vehicleJourney),
		);

		// Certains SAE recalent plusieurs véhicules sur un point identique du tracé : on les écarte
		// juste avant publication pour qu'ils restent tous visibles et sélectionnables sur la carte.
		const scatteredCount = scatterOverlappingPositions(activeJourneys.values(), source.log);

		const computeTime = watch.step();
		source.log.info(
			`Computed ${activeJourneys.size} journeys, ${paths.size} paths in ${watch.total()}ms (download ${downloadTime}ms, compute ${computeTime}ms)${scatteredCount > 0 ? `, ${scatteredCount} overlapping positions scattered` : ""}${stackedCount > 0 ? `, ${stackedCount} stopped positions queued` : ""}`,
		);

		// Écrit en toute fin de bloc `try` : la fenêtre de grâce se mesure depuis le dernier cycle
		// effectivement publié. En cas d'échec (téléchargement du flux RT le plus souvent), rien n'est
		// publié et l'affichage date toujours du dernier succès : la fenêtre doit remonter jusqu'à lui.
		source.lastComputeAtMs = nowMs;
		source.computedJourneyPublications = computedJourneyPublications;
		source.bearingTracks = bearingTracks;

		const journeys = Array.from(activeJourneys.values());

		if (source.options.hasRealVehicles === false) {
			for (const journey of journeys) {
				journey.hasRealVehicle = false;
			}
		}

		return {
			journeys,
			paths: Object.fromEntries(paths),
			withdrawnJourneyIds,
		};
	} catch (cause) {
		if (cause instanceof DeadlineExceededError) throw cause;
		throw new Error("Failed to compute vehicle journeys", { cause });
	}
}

/**
 * Arrêts du flux temps réel effectivement desservis par une course déviée. Un arrêt rattaché à une
 * station desservie du GTFS (`parent_station`) la rejoint comme un quai de plus : la station est
 * alors republiée ici, complétée, et remplace celle du GTFS statique. Les autres sont érigés chacun
 * en sa propre station. Un arrêt que le flux déclare sans qu'aucune course ne le desserve
 * n'intéresse personne.
 */
export function collectRealtimeStopAreas(source: Source) {
	const stopAreas = new Map<string, StopArea>();
	const gtfs = source.gtfs;
	if (gtfs === undefined) return stopAreas;

	for (const journeyKey of source.modifiedJourneyKeys) {
		const journey = gtfs.journeys.get(journeyKey);
		if (journey === undefined) continue;

		for (const call of journey.calls) {
			if (call.status === "SKIPPED" || gtfs.stops.has(call.stop.id)) continue;

			const { parentStationId } = call.stop;
			const station = parentStationId !== undefined ? gtfs.stopAreas.get(parentStationId) : undefined;
			if (station !== undefined) {
				const current = stopAreas.get(station.id) ?? station;
				if (current.stops.some(({ id }) => id === call.stop.id)) continue;
				// La position reste celle de la station : elle se place là où ses courses s'arrêtent d'ordinaire.
				const { id, name, latitude, longitude } = station;
				stopAreas.set(id, new StopArea(id, name, latitude, longitude, [...current.stops, call.stop]));
				continue;
			}

			if (stopAreas.has(call.stop.id)) continue;
			const { id, name, latitude, longitude } = call.stop;
			stopAreas.set(id, new StopArea(id, name, latitude, longitude, [call.stop]));
		}
	}

	return stopAreas;
}
