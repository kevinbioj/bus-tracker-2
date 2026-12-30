import {
	JOURNEY_CALLS_REPLY_CHANNEL,
	type JourneyCallsReplyCall,
	type JourneyFares,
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

export async function requestJourneyCalls(providerId: string, journeys: JourneyDate[]) {
	return (await requestReply(journeyCallsRequestChannel(providerId), { journeys }))?.journeys;
}

type ScheduledJourney = { calls: JourneyCallsReplyCall[]; fares?: JourneyFares };

/**
 * `null` : le provider ne connaît pas la course. Retenu aussi, pour ne pas la lui redemander sans fin.
 * Peu de temps : la réponse porte l'heure réelle des passages à venir.
 */
const callsCache = useCache<ScheduledJourney | null>(10_000, 1_024);

export function findScheduledJourney(providerId: string, journey: JourneyDate) {
	return callsCache.getOrLoad(`${providerId}|${journey.serviceDate}|${journey.journeyRef}`, async () => {
		const request = { journeys: [journey], fares: true };
		const reply = await requestReply(journeyCallsRequestChannel(providerId), request, VISITOR_TIMEOUT_MS);
		// Levée plutôt que renvoyée : une panne ne doit pas entrer dans le cache.
		if (reply === undefined) throw httpError(503, "Journey calls are temporarily unavailable.");
		const found = reply.journeys[0];
		return found?.calls === undefined ? null : { calls: found.calls, fares: found.fares };
	});
}
