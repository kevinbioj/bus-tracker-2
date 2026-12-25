import {
	JOURNEY_CALLS_REPLY_CHANNEL,
	type JourneyCallsReplyCall,
	journeyCallsReplySchema,
	journeyCallsRequestChannel,
} from "@bus-tracker/contracts";

import { httpError } from "../../utils/http-errors.js";
import { useCache } from "../../utils/use-cache.js";
import { createRedisRpc } from "../redis-rpc.js";

/** Un visiteur attend la réponse, contrairement à la complétion de l'historique. */
const VISITOR_TIMEOUT_MS = 3_000;

const requestReply = createRedisRpc({
	name: "journey calls",
	replyChannel: JOURNEY_CALLS_REPLY_CHANNEL,
	replySchema: journeyCallsReplySchema,
	timeoutMs: 10_000,
});

type JourneyDate = { journeyRef: string; serviceDate: string };

export async function requestJourneyCalls(providerId: string, journeys: JourneyDate[], timeoutMs?: number) {
	return (await requestReply(journeyCallsRequestChannel(providerId), { journeys }, timeoutMs))?.journeys;
}

/** `null` : le provider ne connaît pas la course. Retenu aussi, pour ne pas la lui redemander sans fin. */
const callsCache = useCache<JourneyCallsReplyCall[] | null>(60_000, 1_024);

/**
 * Desserte théorique d'une course que personne ne suit : les courses suivies ont la leur, à jour, dans
 * `/vehicle-journeys/:id`.
 */
export function findScheduledCalls(providerId: string, journey: JourneyDate) {
	return callsCache.getOrLoad(`${providerId}|${journey.serviceDate}|${journey.journeyRef}`, async () => {
		const journeys = await requestJourneyCalls(providerId, [journey], VISITOR_TIMEOUT_MS);
		// Levée plutôt que renvoyée : une panne ne doit pas entrer dans le cache.
		if (journeys === undefined) throw httpError(503, "Journey calls are temporarily unavailable.");
		return journeys[0]?.calls ?? null;
	});
}
