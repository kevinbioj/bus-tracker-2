import type { JourneyCallsReplyCall } from "@bus-tracker/contracts";
import { sql } from "drizzle-orm";

import type { NetworkActivityLevel } from "../core/database/schema.js";
import { getNetworkDataSources } from "../core/services/data-source-service.js";
import { requestJourneyCalls } from "../core/services/journey-calls-service.js";
import { isSmallint, toServiceMinute } from "../utils/service-minutes.js";

import { noCalls, toCompactCalls } from "./compact-calls.js";
import { executeRegistration } from "./execute-registration.js";
import { importJourneyStops, type JourneyStopKey } from "./import/import-journey-stops.js";

export type JourneyActivityCompletion = {
	vehicleId: number;
	serviceDate: string;
	tripId: string;
	journeyRef: string;
};

const minuteOf = (serviceDate: string, time: string | undefined) => {
	if (time === undefined) return null;
	const minute = toServiceMinute(serviceDate, time);
	return isSmallint(minute) ? minute : null;
};

export async function completeJourneyActivities(
	network: { id: number; activityLevel: Exclude<NetworkActivityLevel, "LINE"> },
	completions: JourneyActivityCompletion[],
): Promise<JourneyActivityCompletion[]> {
	const networkSources = (await getNetworkDataSources()).find((entry) => entry.network.id === network.id);
	const providerIds = [...new Set(networkSources?.sources.map((source) => source.providerId))];
	if (providerIds.length === 0) return completions;

	const requested = completions.map(({ journeyRef, serviceDate }) => ({ journeyRef, serviceDate }));
	const replies = await Promise.all(providerIds.map((providerId) => requestJourneyCalls(providerId, requested)));
	if (replies.every((reply) => reply === undefined)) return [];

	const callsByJourney = new Map<string, JourneyCallsReplyCall[]>();
	for (const reply of replies) {
		for (const { journeyRef, serviceDate, calls } of reply ?? []) {
			const key = `${serviceDate}|${journeyRef}`;
			if (calls !== undefined && calls.length > 0 && !callsByJourney.has(key)) callsByJourney.set(key, calls);
		}
	}

	const withCalls = network.activityLevel === "JOURNEY_CALLS";
	const resolved = completions.flatMap((completion) => {
		const calls = callsByJourney.get(`${completion.serviceDate}|${completion.journeyRef}`);
		return calls === undefined ? [] : [{ ...completion, calls }];
	});
	if (resolved.length === 0) return completions;

	const stops = new Map<string, JourneyStopKey>();
	for (const { calls } of resolved) {
		for (const call of withCalls ? calls : [calls[0]!, calls.at(-1)!]) {
			stops.set(`${call.stopRef}|${call.stopName}`, { ref: call.stopRef, name: call.stopName });
		}
	}
	const stopIdOf = await importJourneyStops(network.id, [...stops.values()]);

	const inputs = resolved.map(({ vehicleId, serviceDate, tripId, calls }) => {
		const firstCall = calls[0]!;
		const lastCall = calls.at(-1)!;
		const compactCalls = withCalls ? toCompactCalls(calls, serviceDate, stopIdOf) : undefined;
		return {
			vehicle_id: vehicleId,
			service_date: serviceDate,
			trip_id: tripId,
			origin_stop_id: stopIdOf(firstCall.stopRef, firstCall.stopName) ?? null,
			departure_minute: minuteOf(serviceDate, firstCall.aimedTime),
			terminus_stop_id: stopIdOf(lastCall.stopRef, lastCall.stopName) ?? null,
			arrival_minute: minuteOf(serviceDate, lastCall.aimedTime),
			...(compactCalls ?? noCalls),
		};
	});

	const completed = await executeRegistration(
		sql`SELECT complete_journey_activities(${JSON.stringify(inputs)}::jsonb)`,
	);
	return completed ? completions : [];
}
