import type { VehicleJourneyCall } from "@bus-tracker/contracts";

import { isSmallint, toServiceMinute } from "../utils/service-minutes.js";
import type { JourneyStopKey } from "./import/import-journey-stops.js";

type ActivityCall = Pick<VehicleJourneyCall, "aimedTime" | "stopRef" | "stopName" | "stopOrder" | "callStatus"> &
	Partial<Pick<VehicleJourneyCall, "expectedTime" | "aimedArrivalTime">>;

type StopIdOf = (ref: string, name: string) => number | undefined;

type CompactCalls = {
	call_orders: number[];
	call_stop_ids: number[];
	call_aimed_minutes: number[];
	call_expected_minutes: (number | null)[];
	call_skipped_orders: number[];
};

const noCalls = {
	call_orders: null,
	call_stop_ids: null,
	call_aimed_minutes: null,
	call_expected_minutes: null,
	call_skipped_orders: null,
} as const;

export function toCompactCalls(
	calls: ActivityCall[],
	serviceDate: string,
	stopIdOf: StopIdOf,
): CompactCalls | undefined {
	const compact: CompactCalls = {
		call_orders: [],
		call_stop_ids: [],
		call_aimed_minutes: [],
		call_expected_minutes: [],
		call_skipped_orders: [],
	};

	for (const call of calls) {
		const stopId = stopIdOf(call.stopRef, call.stopName);
		const aimed = toServiceMinute(serviceDate, call.aimedTime);
		const expected = call.expectedTime !== undefined ? toServiceMinute(serviceDate, call.expectedTime) : null;
		if (
			stopId === undefined ||
			!isSmallint(call.stopOrder) ||
			!isSmallint(aimed) ||
			(expected !== null && !isSmallint(expected))
		) {
			return undefined;
		}

		compact.call_orders.push(call.stopOrder);
		compact.call_stop_ids.push(stopId);
		compact.call_aimed_minutes.push(aimed);
		compact.call_expected_minutes.push(expected);
		if (call.callStatus === "SKIPPED") compact.call_skipped_orders.push(call.stopOrder);
	}

	return compact;
}

export function activityStopKeys(calls: ActivityCall[], withCalls: boolean): JourneyStopKey[] {
	const kept = withCalls ? calls : [calls[0], calls.at(-1)].filter((call) => call !== undefined);
	return kept.map((call) => ({ ref: call.stopRef, name: call.stopName }));
}

const minuteOf = (serviceDate: string, time: string | undefined) => {
	if (time === undefined) return null;
	const minute = toServiceMinute(serviceDate, time);
	return isSmallint(minute) ? minute : null;
};

export function toActivityCalls(calls: ActivityCall[], serviceDate: string, stopIdOf: StopIdOf, withCalls: boolean) {
	const firstCall = calls[0];
	const lastCall = calls.at(-1);
	const compactCalls = withCalls && calls.length > 0 ? toCompactCalls(calls, serviceDate, stopIdOf) : undefined;
	return {
		origin_stop_id: firstCall ? (stopIdOf(firstCall.stopRef, firstCall.stopName) ?? null) : null,
		departure_minute: minuteOf(serviceDate, firstCall?.aimedTime),
		terminus_stop_id: lastCall ? (stopIdOf(lastCall.stopRef, lastCall.stopName) ?? null) : null,
		arrival_minute: minuteOf(serviceDate, lastCall?.aimedArrivalTime ?? lastCall?.aimedTime),
		...(compactCalls ?? noCalls),
	};
}
