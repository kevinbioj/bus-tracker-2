import { setImmediate } from "node:timers/promises";
import {
	JOURNEY_CALLS_REPLY_CHANNEL,
	type JourneyCallsReply,
	type JourneyCallsReplyCall,
	type JourneyCallsRequest,
	journeyCallsRequestChannel,
	journeyCallsRequestSchema,
	localIdOf,
	toRefPart,
} from "@bus-tracker/contracts";
import { captureException } from "@bus-tracker/monitoring";
import { createRedisClient } from "@bus-tracker/redis";
import { ArkErrors } from "arktype";

import { getJourneyKey } from "../model/gtfs.js";
import type { Source } from "../model/source.js";
import type { Trip } from "../model/trip.js";
import { formatCallTime } from "../utils/format-call-time.js";
import { providerLog } from "../utils/logger.js";

type RedisPublisher = { publish: (channel: string, message: string) => Promise<unknown> };

const MAX_PENDING_REQUESTS = 50;

const DEFAULT_REQUEST_TTL_MS = 10_000;

const SERVICE_JOURNEY_INFIX = ":ServiceJourney:";

const tripsByRef = new WeakMap<Map<string, Trip>, Map<string, Trip>>();

function findTrip(source: Source, tripRef: string) {
	const trips = source.gtfs?.trips;
	if (trips === undefined) return;

	const direct = trips.get(tripRef);
	if (direct !== undefined && toRefPart(source.tripRefOf(direct.id)) === tripRef) return direct;
	if (source.options.mapTripRef === undefined && !tripRef.includes(toRefPart(":"))) return;

	let index = tripsByRef.get(trips);
	if (index === undefined) {
		index = new Map(trips.values().map((trip) => [toRefPart(source.tripRefOf(trip.id)), trip]));
		tripsByRef.set(trips, index);
	}
	return index.get(tripRef);
}

export function computeJourneyCalls(sources: Source[], journeyRef: string, serviceDate: string) {
	const infixIndex = journeyRef.indexOf(SERVICE_JOURNEY_INFIX);
	const tripRef = localIdOf(journeyRef, "ServiceJourney");
	if (infixIndex === -1 || tripRef === undefined) return;
	const networkRef = journeyRef.slice(0, infixIndex);
	const date = Temporal.PlainDate.from(serviceDate);

	for (const source of sources) {
		const trip = findTrip(source, tripRef);
		if (trip === undefined) continue;

		const journey = source.gtfs?.journeys.get(getJourneyKey(date, trip.id)) ?? trip.getScheduledJourney(date);
		if (journey === undefined) continue;
		if (source.createNetworkResolver()(trip, journey) !== networkRef) continue;

		const timeZone = trip.route.agency.timeZone;
		const calls = journey.calls;
		return calls.map((call, index): JourneyCallsReplyCall => {
			const isLast = index === calls.length - 1;
			return {
				aimedTime: formatCallTime(
					isLast ? call.aimedArrivalTime : call.aimedDepartureTime,
					call.stop.timeZone,
					timeZone,
				),
				stopRef: source.stopRefOf(networkRef, (call.assignedStop ?? call.stop).id),
				stopName: call.stop.name,
				stopOrder: call.sequence,
				callStatus: call.status,
			};
		});
	}
}

export async function serveJourneyCalls(redis: RedisPublisher, providerId: string, sources: Source[]) {
	const subscriber = createRedisClient({ name: "journey calls" });

	const pending: { request: JourneyCallsRequest; expiresAt: number }[] = [];
	let isDraining = false;
	let droppedCount = 0;

	const answer = async ({ request, expiresAt }: (typeof pending)[number]) => {
		const journeys: JourneyCallsReply["journeys"] = [];
		for (const { journeyRef, serviceDate } of request.journeys) {
			if (expiresAt <= Date.now()) return;
			journeys.push({ journeyRef, serviceDate, calls: computeJourneyCalls(sources, journeyRef, serviceDate) });
			if (journeys.length % 50 === 0) await setImmediate();
		}

		const reply: JourneyCallsReply = { requestId: request.requestId, journeys };
		await redis.publish(JOURNEY_CALLS_REPLY_CHANNEL, JSON.stringify(reply));
	};

	const drain = async () => {
		isDraining = true;
		try {
			while (pending.length > 0) {
				await setImmediate();
				const entry = pending.shift()!;
				try {
					await answer(entry);
				} catch (cause) {
					providerLog.error(`Failed to answer journey calls request ${entry.request.requestId}`, cause);
					captureException(cause);
				}
			}
		} finally {
			isDraining = false;
		}
		if (droppedCount > 0) {
			providerLog.warn(`Dropped ${droppedCount} journey calls requests: too many pending`);
			droppedCount = 0;
		}
	};

	const onRequest = (message: string) => {
		let payload: unknown;
		try {
			payload = JSON.parse(message);
		} catch {}
		const request = journeyCallsRequestSchema(payload);
		if (request instanceof ArkErrors) {
			providerLog.warn(`Rejected a malformed journey calls request: ${message.slice(0, 200)}`);
			return;
		}

		if (pending.length >= MAX_PENDING_REQUESTS) {
			droppedCount += 1;
			return;
		}
		pending.push({ request, expiresAt: request.expiresAt ?? Date.now() + DEFAULT_REQUEST_TTL_MS });

		if (!isDraining) void drain();
	};

	await subscriber.connect();
	await subscriber.subscribe(journeyCallsRequestChannel(providerId), onRequest);

	providerLog.info("Serving journey calls requests");
}
