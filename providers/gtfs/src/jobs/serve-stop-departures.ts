import { setImmediate } from "node:timers/promises";
import {
	localIdOf,
	STOP_DEPARTURES_REPLY_CHANNEL,
	type StopDeparturesReply,
	type StopDeparturesRequest,
	stopDeparturesRequestChannel,
	stopDeparturesRequestSchema,
	toRefPart,
} from "@bus-tracker/contracts";
import { captureException } from "@bus-tracker/monitoring";
import { createRedisClient } from "@bus-tracker/redis";
import { ArkErrors } from "arktype";

import type { Source } from "../model/source.js";
import type { StopArea } from "../model/stop-area.js";
import { providerLog } from "../utils/logger.js";
import { computeStopDepartures } from "./compute-stop-departures.js";

/** Seule la publication est requise : évite d'exposer la variance des types du client Redis. */
type RedisPublisher = { publish: (channel: string, message: string) => Promise<unknown> };

/** Demandes distinctes en attente au-delà desquelles les nouvelles sont ignorées : le serveur se replie alors sur ses courses suivies. */
const MAX_PENDING_REQUESTS = 100;

/** Échéance d'une demande d'un serveur qui n'en transmet pas encore : son propre délai d'attente. */
const DEFAULT_REQUEST_TTL_MS = 2_000;

type PendingRequest = { request: StopDeparturesRequest; requestIds: string[]; expiresAt: number };

const areaIdsByRefPart = new WeakMap<Map<string, StopArea>, Map<string, string>>();

function areaIdOf(stopAreas: Map<string, StopArea> | undefined, refPart: string) {
	if (stopAreas === undefined) return;
	let areaIds = areaIdsByRefPart.get(stopAreas);
	if (areaIds === undefined) {
		areaIds = new Map(stopAreas.keys().map((id) => [toRefPart(id), id]));
		areaIdsByRefPart.set(stopAreas, areaIds);
	}
	return areaIds.get(refPart);
}

/**
 * Retrouve la source qui détient une station et l'identifiant de celle-ci. La référence publiée est
 * de la forme `${networkRef}:StopArea:${areaId}` ; son réseau ne désigne pas la source — une source
 * peut en alimenter plusieurs — c'est la demande qui la nomme. À défaut, la première source qui
 * connaît la station répond.
 */
function locateStopArea(sources: Source[], stopAreaRef: string, sourceId?: string) {
	const refPart = localIdOf(stopAreaRef, "StopArea");
	if (refPart === undefined) return;

	const candidates = sourceId !== undefined ? sources.filter((candidate) => candidate.id === sourceId) : sources;
	for (const source of candidates) {
		const areaId = areaIdOf(source.realtimeStopAreas, refPart) ?? areaIdOf(source.gtfs?.stopAreas, refPart);
		if (areaId !== undefined) return { source, areaId };
	}
}

/**
 * Répond aux demandes de prochains passages du serveur. Le tableau de passages d'une station n'est
 * consulté que lorsqu'un usager clique dessus : le calculer à la demande ne coûte rien au repos, là
 * où publier en continu celui de chaque station encombrerait Redis pour rien.
 */
export async function serveStopDepartures(redis: RedisPublisher, providerId: string, sources: Source[]) {
	const subscriber = createRedisClient({ name: "stop departures" });

	// Les demandes identiques reçues pendant un calcul sont servies par une seule réponse calculée, et
	// le calcul de chacune rend la main à la boucle : une rafale ne monopolise pas le processus.
	const pending = new Map<string, PendingRequest>();
	let isDraining = false;
	let droppedCount = 0;

	const answer = async ({ request, requestIds, expiresAt }: PendingRequest) => {
		if (expiresAt <= Date.now()) return;

		const located = locateStopArea(sources, request.stopAreaRef, request.sourceId);
		// Une station inconnue n'est pas une erreur : la demande est diffusée au provider qui l'a
		// annoncée, mais sa ressource GTFS a pu changer depuis.
		if (located === undefined) return;

		const { departures, excludedJourneys } = computeStopDepartures(
			located.source,
			located.areaId,
			Temporal.Now.instant(),
			{ stopRef: request.stopRef, lineRefs: request.lineRefs, direction: request.direction },
		);

		for (const requestId of requestIds) {
			const reply: StopDeparturesReply = {
				requestId,
				stopAreaRef: request.stopAreaRef,
				departures,
				excludedJourneys: excludedJourneys.length > 0 ? excludedJourneys : undefined,
				passedCallDetection: located.source.options.passedCallDetection ?? "SCHEDULE",
			};
			await redis.publish(STOP_DEPARTURES_REPLY_CHANNEL, JSON.stringify(reply));
		}
	};

	const drain = async () => {
		isDraining = true;
		try {
			while (pending.size > 0) {
				await setImmediate();
				const [key, entry] = pending.entries().next().value!;
				pending.delete(key);
				try {
					await answer(entry);
				} catch (cause) {
					providerLog.error(`Failed to answer stop departures for ${entry.request.stopAreaRef}`, cause);
					captureException(cause);
				}
			}
		} finally {
			isDraining = false;
		}
		if (droppedCount > 0) {
			providerLog.warn(`Dropped ${droppedCount} stop departures requests: too many pending`);
			droppedCount = 0;
		}
	};

	const onRequest = (message: string) => {
		let payload: unknown;
		try {
			payload = JSON.parse(message);
		} catch {}
		const validRequest = stopDeparturesRequestSchema(payload);
		if (validRequest instanceof ArkErrors) {
			providerLog.warn(`Rejected a malformed stop departures request: ${message.slice(0, 200)}`);
			return;
		}

		const key = JSON.stringify([
			validRequest.stopAreaRef,
			validRequest.sourceId,
			validRequest.stopRef,
			validRequest.lineRefs,
			validRequest.direction,
		]);
		const expiresAt = validRequest.expiresAt ?? Date.now() + DEFAULT_REQUEST_TTL_MS;

		const existing = pending.get(key);
		if (existing !== undefined) {
			existing.requestIds.push(validRequest.requestId);
			existing.expiresAt = Math.max(existing.expiresAt, expiresAt);
		} else if (pending.size >= MAX_PENDING_REQUESTS) {
			droppedCount += 1;
			return;
		} else {
			pending.set(key, { request: validRequest, requestIds: [validRequest.requestId], expiresAt });
		}

		if (!isDraining) void drain();
	};

	await subscriber.connect();
	await subscriber.subscribe(stopDeparturesRequestChannel(providerId), onRequest);

	providerLog.info("Serving stop departures requests");
}
