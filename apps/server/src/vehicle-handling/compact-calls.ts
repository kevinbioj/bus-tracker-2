import type { VehicleJourneyCall } from "@bus-tracker/contracts";

import { isSmallint, toServiceMinute } from "../utils/service-minutes.js";

type CompactableCall = Pick<
	VehicleJourneyCall,
	"aimedTime" | "expectedTime" | "stopRef" | "stopName" | "stopOrder" | "callStatus"
>;

export type CompactCalls = {
	call_orders: number[];
	call_stop_ids: number[];
	call_aimed_minutes: number[];
	call_expected_minutes: (number | null)[];
	call_skipped_orders: number[];
};

export function toCompactCalls(
	calls: CompactableCall[],
	serviceDate: string,
	stopIdOf: (ref: string, name: string) => number | undefined,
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

export const noCalls = {
	call_orders: null,
	call_stop_ids: null,
	call_aimed_minutes: null,
	call_expected_minutes: null,
	call_skipped_orders: null,
} as const;
