import { randomUUID } from "node:crypto";
import {
	JOURNEY_CALLS_REPLY_CHANNEL,
	type JourneyCallsReply,
	journeyCallsReplySchema,
	journeyCallsRequestChannel,
} from "@bus-tracker/contracts";
import { createRedisClient } from "@bus-tracker/redis";
import { ArkErrors } from "arktype";

const REPLY_TIMEOUT_MS = 10_000;

type RequestedJourney = { journeyRef: string; serviceDate: string };

type PendingRequest = {
	resolve: (journeys: JourneyCallsReply["journeys"] | undefined) => void;
	timeout: NodeJS.Timeout;
};

const pendingRequests = new Map<string, PendingRequest>();

function settle(requestId: string, journeys: JourneyCallsReply["journeys"] | undefined) {
	const pending = pendingRequests.get(requestId);
	if (pending === undefined) return;
	pendingRequests.delete(requestId);
	clearTimeout(pending.timeout);
	pending.resolve(journeys);
}

function onReply(message: string) {
	try {
		const reply = journeyCallsReplySchema(JSON.parse(message));
		if (reply instanceof ArkErrors) {
			console.warn("⚠ Rejected a malformed journey calls reply:", reply.toString());
			return;
		}
		settle(reply.requestId, reply.journeys);
	} catch (error) {
		console.error("✘ Failed to handle a journey calls reply:", error);
	}
}

let publisherPromise: Promise<ReturnType<typeof createRedisClient>> | undefined;

function getPublisher() {
	publisherPromise ??= (async () => {
		const publisher = createRedisClient({ name: "journey calls publisher" });
		const subscriber = createRedisClient({ name: "journey calls subscriber" });
		await Promise.all([publisher.connect(), subscriber.connect()]);
		await subscriber.subscribe(JOURNEY_CALLS_REPLY_CHANNEL, onReply);
		return publisher;
	})().catch((error) => {
		publisherPromise = undefined;
		throw error;
	});
	return publisherPromise;
}

export async function requestJourneyCalls(providerId: string, journeys: RequestedJourney[]) {
	const publisher = await getPublisher();
	if (!publisher.isReady) return;

	const requestId = randomUUID();
	const result = new Promise<JourneyCallsReply["journeys"] | undefined>((resolve) => {
		const timeout = setTimeout(() => settle(requestId, undefined), REPLY_TIMEOUT_MS);
		timeout.unref?.();
		pendingRequests.set(requestId, { resolve, timeout });
	});

	try {
		await publisher.publish(
			journeyCallsRequestChannel(providerId),
			JSON.stringify({ requestId, journeys, expiresAt: Date.now() + REPLY_TIMEOUT_MS }),
		);
	} catch (error) {
		console.error("✘ Failed to publish a journey calls request:", error);
		settle(requestId, undefined);
	}

	return result;
}
