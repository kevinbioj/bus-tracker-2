import {
	JOURNEY_CALLS_REPLY_CHANNEL,
	journeyCallsReplySchema,
	journeyCallsRequestChannel,
} from "@bus-tracker/contracts";

import { createRedisRpc } from "../redis-rpc.js";

const requestReply = createRedisRpc({
	name: "journey calls",
	replyChannel: JOURNEY_CALLS_REPLY_CHANNEL,
	replySchema: journeyCallsReplySchema,
	timeoutMs: 10_000,
});

export async function requestJourneyCalls(providerId: string, journeys: { journeyRef: string; serviceDate: string }[]) {
	return (await requestReply(journeyCallsRequestChannel(providerId), { journeys }))?.journeys;
}
