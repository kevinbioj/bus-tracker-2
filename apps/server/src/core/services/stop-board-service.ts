import {
	getCallOnDemand,
	type StopCallDirection,
	type StopPoint,
	type VehicleJourneyCall,
} from "@bus-tracker/contracts";
import { inArray } from "drizzle-orm";

import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { vehiclesTable } from "../database/schema.js";
import { effectiveTime } from "../journey.js";
import { journeysOfNetwork } from "../store/journey-store.js";
import { journeyKeyOf, type ResolvedDeparture, toPublicDeparture } from "./departure.js";
import { findLinesRefs, resolveLineRefs } from "./ref-service.js";
import { findStopAlerts } from "./service-alert-service.js";
import { onStopAreasInvalidated, resolveStop, type StopArea } from "./stop-area-service.js";
import { requestStopDepartures, type StopDeparturesResult } from "./stop-departures-service.js";

/** Portée du tableau de passages, alignée sur celle du processeur. */
const DEPARTURES_HORIZON_MS = 2 * 60 * 60 * 1000;

export const DEPARTURES_LIMIT = 15;

/**
 * Au-delà, la position d'un véhicule est jugée figée — le véhicule s'est délocalisé : elle ne dit
 * plus ni où il en est de sa course, ni s'il stationne à l'arrêt.
 */
const STALE_POSITION_MS = 5 * 60 * 1000;

/**
 * Heures d'un passage dans le sens du tableau. L'arrivée n'est publiée à part que lorsqu'elle diffère
 * du départ : sinon, c'est l'heure de la desserte.
 */
function callTimesOf(call: VehicleJourneyCall, direction: StopCallDirection) {
	if (direction === "arrivals" && call.aimedArrivalTime !== undefined) {
		return { aimedTime: call.aimedArrivalTime, expectedTime: call.expectedArrivalTime };
	}
	return { aimedTime: call.aimedTime, expectedTime: call.expectedTime };
}

/**
 * Complète la réponse du provider par les courses réellement suivies. Elle prend le relais lorsque
 * le provider ne répond pas, et couvre à elle seule ce que l'horaire théorique ignore : les courses
 * supplémentaires, les dessertes ajoutées par une déviation, et les véhicules suivis en GPS dont
 * aucune course théorique ne porte la trace.
 */
function mergeTrackedJourneys(
	{ stopArea, stopPointRef, stopRefs }: { stopArea: StopArea; stopPointRef?: string; stopRefs: Set<string> },
	{ departures, excludedJourneys, passedCallDetection }: StopDeparturesResult,
	nowMs: number,
	direction: StopCallDirection,
) {
	const untilMs = nowMs + DEPARTURES_HORIZON_MS;
	const stationStopRefs = new Set(stopArea.stopRefs);

	const merged: ResolvedDeparture[] = departures.map((departure) => ({ ...departure, tracked: false, atStop: false }));

	const byJourneyId = new Map(
		merged.flatMap((departure) => (departure.journeyId !== undefined ? [[departure.journeyId, departure]] : [])),
	);
	const byJourneyKey = new Map(
		merged.flatMap((departure) => {
			const key = journeyKeyOf(departure);
			return key !== undefined ? [[key, departure] as const] : [];
		}),
	);

	// Courses que la configuration de la source a écartées du tableau : elles ne doivent pas y revenir
	// par le suivi.
	const excludedJourneyIds = new Set(
		excludedJourneys.flatMap(({ journeyId }) => (journeyId !== undefined ? [journeyId] : [])),
	);
	const excludedJourneyKeys = new Set(
		excludedJourneys.flatMap((excluded) => {
			const key = journeyKeyOf(excluded);
			return key !== undefined ? [key] : [];
		}),
	);

	const passed = new Set<ResolvedDeparture>();

	for (const journey of stopArea.networkIds.flatMap(journeysOfNetwork)) {
		const journeyKey = journeyKeyOf(journey);
		if (excludedJourneyIds.has(journey.id) || (journeyKey !== undefined && excludedJourneyKeys.has(journeyKey))) {
			continue;
		}

		// Pour un véhicule suivi en GPS, le processeur ne publie que les dessertes à partir de son
		// arrêt courant (séquence, à défaut identifiant d'arrêt) : la liste publiée *est* sa
		// progression. Une desserte qui y figure n'est pas encore passée, quelle que soit l'heure — tant
		// que la position est fraîche : figée, elle retient la course sur des arrêts déjà desservis, et
		// le passage est alors jugé sur l'horaire.
		const freshPosition = nowMs - Date.parse(journey.position.recordedAt) <= STALE_POSITION_MS;
		const followsVehicle = passedCallDetection === "VEHICLE" && journey.position.type === "GPS" && freshPosition;

		const known = byJourneyId.get(journey.id) ?? (journeyKey !== undefined ? byJourneyKey.get(journeyKey) : undefined);
		if (known?.canceled === true) continue;

		// Les dessertes publiées commencent à l'arrêt en cours : le véhicule stationne à la station
		// lorsqu'il est à l'arrêt et que la première desserte encore assurée en fait partie.
		const currentCall = journey.calls?.find((call) => call.callStatus !== "SKIPPED");
		const lastCall = journey.calls?.at(-1);
		// Terminus effectif : une déviation ou le temps réel peuvent avoir retiré les derniers arrêts.
		const terminusCall = journey.calls?.findLast((call) => call.callStatus !== "SKIPPED");
		const realtime = journey.calls?.some((call) => call.expectedTime !== undefined) ? true : undefined;

		// Une déviation peut troquer un quai de la station contre un arrêt provisoire : la course la dessert
		// toujours, c'est l'arrêt provisoire qui compte — le provider n'annonce plus que lui. Au tableau du seul quai
		// délaissé, en revanche, la course reste annoncée, non desservie : rien d'autre n'y dirait qu'elle n'y passe pas.
		const stationCalls = journey.calls?.filter((call) => stationStopRefs.has(call.stopRef)) ?? [];
		const relocated =
			stationCalls.some((call) => call.relocated === true) ||
			(stationCalls.some((call) => call.callStatus === "UNSCHEDULED") &&
				stationCalls.some((call) => call.callStatus === "SKIPPED"));

		let matched = false;
		for (const call of journey.calls ?? []) {
			if (!stopRefs.has(call.stopRef)) continue;
			if (stopPointRef === undefined && relocated && call.callStatus === "SKIPPED") continue;
			// Comme dans le processeur : ni le terminus, théorique ou effectif, où la course s'achève, ni
			// un arrêt interdit à la montée ne sont des départs. Les dessertes publiées partant de l'arrêt
			// courant, le terminus de départ n'y figure plus une fois la course partie : à l'arrivée, seul
			// l'arrêt interdit à la descente est écarté, le provider écartant l'origine des passages connus.
			if (direction === "arrivals") {
				if (call.flags?.includes("NO_DROP_OFF")) continue;
			} else if (call === lastCall || call === terminusCall || call.flags?.includes("NO_PICKUP")) {
				continue;
			}

			const atStop = freshPosition && journey.position.atStop && call === currentCall;
			const { aimedTime, expectedTime } = callTimesOf(call, direction);

			// Un véhicule à quai reste affiché même si son heure de départ est dépassée : il est là. Il
			// en va de même, si la source le demande, de tout véhicule qui n'a pas encore atteint l'arrêt.
			const effectiveMs = Date.parse(expectedTime ?? aimedTime);
			if (Number.isNaN(effectiveMs) || effectiveMs > untilMs) continue;
			if (effectiveMs < nowMs && !atStop && !followsVehicle) continue;

			matched = true;

			if (known !== undefined) {
				known.tracked = true;
				known.atStop = atStop;
				known.journeyId = journey.id;
				// La course suivie connaît sa ligne, même quand la référence du processeur n'a rien donné.
				if (journey.lineId !== undefined) {
					known.lineId = journey.lineId;
					known.lineNetworkId = journey.networkId;
				}
				// Le store tient l'état le plus récent de la course : ses heures priment sur celles que
				// le processeur a calculées pour répondre.
				known.expectedTime = expectedTime ?? known.expectedTime;
				known.callStatus = call.callStatus;
				// Les dessertes publiées partent de l'arrêt courant : le processeur, qui voit la course
				// entière, a pu y trouver du temps réel que celles-ci n'ont plus.
				known.realtime = known.realtime ?? realtime;
				// Les dessertes publiées vont jusqu'au terminus : la course suivie sait où elle s'achève.
				if (direction === "arrivals") known.terminus = call === terminusCall;
				known.platformName = call.platformName ?? known.platformName;
				// Calculée avec le véhicule effectivement affecté, elle est la plus juste des deux.
				known.destination = journey.destination ?? known.destination;
				known.direction = journey.direction ?? known.direction;
				// Code mission et accessibilité peuvent dépendre du véhicule affecté : ceux de la course
				// suivie priment, ceux du processeur à défaut.
				known.missionCode = journey.missionCode ?? known.missionCode;
				known.wheelchairAccessible = journey.wheelchairAccessible ?? known.wheelchairAccessible;
				known.bikesAllowed = journey.bikesAllowed ?? known.bikesAllowed;
				known.vehicleId = journey.vehicle?.id;
				known.vehicleNumber = journey.vehicle?.number;
				known.voitureNumber = journey.voitureNumber ?? known.voitureNumber;
				break;
			}

			const departure: ResolvedDeparture = {
				tracked: true,
				atStop,
				stopRef: call.stopRef,
				stopName: call.stopName,
				platformName: call.platformName,
				lineId: journey.lineId,
				lineNetworkId: journey.lineId !== undefined ? journey.networkId : undefined,
				direction: journey.direction,
				destination: journey.destination,
				missionCode: journey.missionCode,
				wheelchairAccessible: journey.wheelchairAccessible,
				bikesAllowed: journey.bikesAllowed,
				vehicleId: journey.vehicle?.id,
				vehicleNumber: journey.vehicle?.number,
				voitureNumber: journey.voitureNumber,
				aimedTime,
				expectedTime,
				callStatus: call.callStatus,
				temporary: call.temporary === true || (relocated && call.callStatus === "UNSCHEDULED") ? true : undefined,
				relocated: call.relocated === true || (relocated && call.callStatus === "UNSCHEDULED") ? true : undefined,
				onDemand: direction === "arrivals" ? undefined : getCallOnDemand(call.flags),
				realtime,
				terminus: direction === "arrivals" ? call === terminusCall : undefined,
				journeyId: journey.id,
				journeyRef: journey.journeyRef,
				serviceDate: journey.serviceDate,
			};
			merged.push(departure);
			byJourneyId.set(journey.id, departure);
			if (journeyKey !== undefined) byJourneyKey.set(journeyKey, departure);
			break;
		}

		// Le véhicule a déjà dépassé la station, même si l'heure prévue n'est pas encore atteinte (il
		// est en avance sur le temps réel annoncé) : le passage n'est plus à venir.
		if (followsVehicle && !matched && known !== undefined) {
			passed.add(known);
		}
	}

	// Le provider garde un départ tardif de terminus tant que sa course est publiée : il n'est à venir
	// que si le véhicule suivi y attend encore.
	return merged.filter(
		(departure) =>
			!passed.has(departure) &&
			(departure.tracked || departure.origin !== true || Date.parse(effectiveTime(departure)) >= nowMs),
	);
}

async function resolveLineIds(departures: ResolvedDeparture[]) {
	const lines = await resolveLineRefs(
		departures.flatMap((departure) =>
			departure.lineId === undefined && departure.lineRef !== undefined ? [departure.lineRef] : [],
		),
	);

	for (const departure of departures) {
		if (departure.lineId !== undefined || departure.lineRef === undefined) continue;
		const line = lines.get(departure.lineRef);
		departure.lineId = line?.id;
		departure.lineNetworkId = line?.networkId;
	}
}

async function resolveVehicleTypes(departures: ResolvedDeparture[]) {
	const vehicleIds = [
		...new Set(departures.flatMap((departure) => (departure.vehicleId !== undefined ? [departure.vehicleId] : []))),
	];
	if (vehicleIds.length === 0) return;

	const vehicles = await database
		.select({ id: vehiclesTable.id, type: vehiclesTable.type })
		.from(vehiclesTable)
		.where(inArray(vehiclesTable.id, vehicleIds));
	const types = new Map(vehicles.map(({ id, type }) => [id, type ?? undefined]));

	for (const departure of departures) {
		if (departure.vehicleId === undefined) continue;
		departure.vehicleType = types.get(departure.vehicleId);
	}
}

/** Quais tels que servis au client : leurs lignes n'ont servi qu'au filtre. */
const publicStopPoints = (stopPoints: StopPoint[]) =>
	stopPoints.map(({ lineRefs, lineDestinations, ...stopPoint }) => stopPoint);

/**
 * Le client sonde le tableau toutes les 5 s : le cache, plus court, ne fait que mutualiser les
 * demandes simultanées de plusieurs visiteurs sur une même station sans rendre de réponse périmée.
 */
const boardsCache = useCache<StopBoardResult>(4_000, 1_024);

// Les tableaux ne vivent que quelques secondes : inutile de les trier par source.
onStopAreasInvalidated(() => boardsCache.clear());

function toStopDeparturesPayload(
	stopArea: StopArea,
	stopPointRef: string | undefined,
	departures: ResolvedDeparture[],
	lineIds: number[] | undefined,
) {
	return {
		// La position permet au client de garder la station sélectionnée visible à tout niveau de zoom.
		stop: {
			ref: stopArea.ref,
			name: stopArea.name,
			code: stopArea.code,
			latitude: stopArea.latitude,
			longitude: stopArea.longitude,
			mode: stopArea.mode,
			// Le tableau propose aussi les arrivées : la source l'a voulu pour cette station.
			arrivals: stopArea.arrivals === true,
			networkId: stopArea.networkId,
			// Tous les réseaux de la station : le client en tire numéros et couleurs des lignes.
			networkIds: stopArea.networkIds,
			stopPoints: publicStopPoints(stopArea.stopPoints ?? []),
		},
		stopPointRef,
		// Un passage dont la ligne reste inconnue n'aurait qu'un « ? » à montrer : il est écarté, avant la
		// limite pour que le tableau reste plein — comme, sur une ligne filtrée, ceux des autres lignes.
		departures: departures
			.filter(
				(departure) => departure.lineId !== undefined && (lineIds === undefined || lineIds.includes(departure.lineId)),
			)
			.slice(0, DEPARTURES_LIMIT)
			.map(toPublicDeparture),
		at: Temporal.Now.instant(),
	};
}

export type StopDeparturesPayload = ReturnType<typeof toStopDeparturesPayload>;

export type StopBoard = {
	stopArea: StopArea;
	stopPointRef?: string;
	departures: ResolvedDeparture[];
	payload: StopDeparturesPayload;
};

type StopBoardResult = { board: StopBoard } | { status: 400 | 404; error: string };

export const stopBoardKeyOf = (ref: string, direction: StopCallDirection, lineIds?: number[]) =>
	`${ref}|${direction}|${lineIds?.join(",") ?? ""}`;

export function loadStopBoard(ref: string, direction: StopCallDirection, lineIds?: number[]) {
	return boardsCache.getOrLoad(stopBoardKeyOf(ref, direction, lineIds), () =>
		computeStopBoard(ref, direction, lineIds),
	);
}

export async function buildStopDepartures(ref: string, direction: StopCallDirection, lineIds?: number[]) {
	const result = await loadStopBoard(ref, direction, lineIds);
	if ("error" in result) return { status: result.status, error: result.error };
	return { payload: result.board.payload };
}

async function computeStopBoard(
	ref: string,
	direction: StopCallDirection,
	lineIds: number[] | undefined,
): Promise<StopBoardResult> {
	const lineRefs = lineIds !== undefined ? await findLinesRefs(lineIds) : undefined;
	if (lineRefs !== undefined && lineRefs.length === 0) {
		return { status: 400, error: `No line was found with id '${lineIds?.join("', '")}'.` };
	}

	const stop = await resolveStop(ref);
	if (stop === undefined) {
		return { status: 404, error: `No stop area was found for ref "${ref}".` };
	}
	const { stopArea, stopPointRef } = stop;
	if (direction === "arrivals" && stopArea.arrivals !== true) {
		return { status: 400, error: `Stop area "${stopArea.ref}" does not offer arrivals.` };
	}

	const nowMs = Date.now();
	const departures = mergeTrackedJourneys(
		stop,
		await requestStopDepartures({
			providerId: stopArea.providerId,
			sourceId: stopArea.sourceId,
			stopAreaRef: stopArea.ref,
			stopRef: stopPointRef,
			// Le provider écarte les autres lignes avant sa limite : le tableau reste plein.
			lineRefs,
			direction,
		}),
		nowMs,
		direction,
	);
	await Promise.all([resolveLineIds(departures), resolveVehicleTypes(departures)]);

	departures.sort((a, b) => Date.parse(effectiveTime(a)) - Date.parse(effectiveTime(b)));

	return {
		board: {
			stopArea,
			stopPointRef,
			departures,
			payload: toStopDeparturesPayload(stopArea, stopPointRef, departures, lineIds),
		},
	};
}

export async function buildStopAlerts(ref: string) {
	const stop = await resolveStop(ref);
	if (stop === undefined) return undefined;

	// Un quai choisi ne perd pas l'info trafic de sa station : celle-ci le vise aussi.
	return findStopAlerts(stop.stopArea, stop.stopRefs);
}
