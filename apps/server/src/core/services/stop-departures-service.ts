import {
	type ExcludedStopDepartureJourney,
	type PassedCallDetection,
	STOP_DEPARTURES_REPLY_CHANNEL,
	type StopCallDirection,
	type StopDeparture,
	stopDeparturesReplySchema,
	stopDeparturesRequestChannel,
} from "@bus-tracker/contracts";

import { createRedisRpc } from "../redis-rpc.js";

export type StopDeparturesResult = {
	departures: StopDeparture[];
	/** Courses dont le passage a été écarté du tableau. */
	excludedJourneys: ExcludedStopDepartureJourney[];
	passedCallDetection: PassedCallDetection;
};

/**
 * Le provider calcule la réponse en mémoire : au-delà de ce délai, c'est qu'il est arrêté, saturé, ou
 * qu'il ne connaît plus la station. Le repli sur les courses suivies prend alors le relais, mieux vaut
 * une réponse partielle qu'une attente.
 */
const requestReply = createRedisRpc({
	name: "stop departures",
	replyChannel: STOP_DEPARTURES_REPLY_CHANNEL,
	replySchema: stopDeparturesReplySchema,
	timeoutMs: 2_000,
});

/**
 * Prochains passages d'une station selon le provider qui la détient, au départ ou à l'arrivée. Sans
 * réponse, le résultat est vide et le jugement des passages le plus prudent, à l'heure : l'appelant
 * complète de toute façon avec les courses qu'il suit lui-même.
 */
export async function requestStopDepartures({
	providerId,
	sourceId,
	stopAreaRef,
	stopRef,
	lineRefs,
	direction,
}: {
	providerId: string;
	sourceId: string;
	stopAreaRef: string;
	/** Restreint le tableau à un quai de la station. */
	stopRef?: string;
	/** Restreint le tableau aux passages d'une ligne, désignée par toutes ses références. */
	lineRefs?: string[];
	/** Absent : les départs. */
	direction?: StopCallDirection;
}): Promise<StopDeparturesResult> {
	const reply = await requestReply(stopDeparturesRequestChannel(providerId), {
		stopAreaRef,
		sourceId,
		stopRef,
		lineRefs,
		direction,
	});
	return {
		departures: reply?.departures ?? [],
		excludedJourneys: reply?.excludedJourneys ?? [],
		passedCallDetection: reply?.passedCallDetection ?? "SCHEDULE",
	};
}
