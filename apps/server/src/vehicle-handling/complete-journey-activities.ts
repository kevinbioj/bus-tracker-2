import type { JourneyCallsReplyCall } from "@bus-tracker/contracts";
import { sql } from "drizzle-orm";

import type { NetworkActivityLevel } from "../core/database/schema.js";
import { getNetworkDataSources } from "../core/services/data-source-service.js";
import { requestJourneyCalls } from "../core/services/journey-calls-service.js";
import { executeRegistration } from "./execute-registration.js";
import { importJourneyStops } from "./import/import-journey-stops.js";
import { activityStopKeys, toActivityCalls } from "./journey-activity-rows.js";

export type JourneyActivityCompletion = {
	vehicleId: number;
	serviceDate: string;
	tripId: string;
	journeyRef: string;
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

	const stopIdOf = await importJourneyStops(
		network.id,
		resolved.flatMap(({ calls }) => activityStopKeys(calls, withCalls)),
	);

	const inputs = resolved.map(({ vehicleId, serviceDate, tripId, calls }) => ({
		vehicle_id: vehicleId,
		service_date: serviceDate,
		trip_id: tripId,
		...toActivityCalls(calls, serviceDate, stopIdOf, withCalls),
	}));

	const completed = await executeRegistration(
		sql`SELECT complete_journey_activities(${JSON.stringify(inputs)}::text::jsonb)`,
	);
	return completed ? completions : [];
}
