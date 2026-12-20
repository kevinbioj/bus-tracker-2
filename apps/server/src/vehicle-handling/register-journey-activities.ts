import { localIdOf } from "@bus-tracker/contracts";
import { sql } from "drizzle-orm";

import type { NetworkActivityLevel } from "../core/database/schema.js";
import type { DisposeableVehicleJourney } from "../types/disposeable-vehicle-journey.js";
import { isSmallint, toServiceMinute } from "../utils/service-minutes.js";

import { executeRegistration } from "./execute-registration.js";
import { importJourneyStops, type JourneyStopKey } from "./import/import-journey-stops.js";

const LAST_WRITE_RETENTION_MS = 90 * 60_000;

type LastWrite = { tripId: string; headOrder: number | undefined; recordedMinute: number; recordedAtMs: number };

type JourneyCall = NonNullable<DisposeableVehicleJourney["calls"]>[number];

type CompactCalls = {
	call_orders: number[];
	call_stop_ids: number[];
	call_aimed_minutes: number[];
	call_expected_minutes: (number | null)[];
	call_skipped_orders: number[];
};

type RegisterJourneyActivityInput = {
	vehicle_id: number;
	line_id: number;
	service_date: string;
	trip_id: string;
	direction_id: 0 | 1 | null;
	voiture_number: string | null;
	origin_stop_id: number | null;
	departure_minute: number | null;
	terminus_stop_id: number | null;
	arrival_minute: number | null;
	recorded_minute: number;
	gps: boolean;
} & (CompactCalls | { [K in keyof CompactCalls]: null });

const lastWrites = new Map<number, LastWrite>();
let lastSweepAtMs = Date.now();

export function isJourneyActivityWriteDue(
	lastWrite: LastWrite | undefined,
	tripId: string,
	headOrder: number | undefined,
	recordedMinute: number,
) {
	return (
		lastWrite === undefined ||
		lastWrite.tripId !== tripId ||
		lastWrite.headOrder !== headOrder ||
		lastWrite.recordedMinute !== recordedMinute
	);
}

export function toCompactCalls(
	calls: JourneyCall[],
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

const noCalls = {
	call_orders: null,
	call_stop_ids: null,
	call_aimed_minutes: null,
	call_expected_minutes: null,
	call_skipped_orders: null,
} as const;

function sweepLastWrites(nowMs: number) {
	if (nowMs - lastSweepAtMs < LAST_WRITE_RETENTION_MS) return;
	lastSweepAtMs = nowMs;
	for (const [vehicleId, { recordedAtMs }] of lastWrites) {
		if (nowMs - recordedAtMs >= LAST_WRITE_RETENTION_MS) lastWrites.delete(vehicleId);
	}
}

export async function registerJourneyActivities(
	vehicleJourneys: DisposeableVehicleJourney[],
	network: { id: number; activityLevel: Exclude<NetworkActivityLevel, "LINE"> },
) {
	const nowMs = Date.now();
	sweepLastWrites(nowMs);

	const withCalls = network.activityLevel === "JOURNEY_CALLS";

	const dueJourneys: {
		journey: DisposeableVehicleJourney;
		vehicleId: number;
		lineId: number;
		tripId: string;
		serviceDate: string;
		write: LastWrite;
	}[] = [];
	const stops = new Map<string, JourneyStopKey>();
	const addStop = (call: JourneyCall | undefined) => {
		if (call !== undefined) stops.set(`${call.stopRef}|${call.stopName}`, { ref: call.stopRef, name: call.stopName });
	};

	for (const journey of vehicleJourneys) {
		const vehicleId = journey.vehicle?.id;
		const { journeyRef, lineId } = journey;
		if (vehicleId === undefined || lineId === undefined || journeyRef === undefined) continue;

		const tripId = localIdOf(journeyRef, "ServiceJourney") ?? journeyRef;
		const serviceDate = (
			journey.serviceDate ? Temporal.PlainDate.from(journey.serviceDate) : Temporal.Now.plainDateISO()
		).toString();
		const recordedAt = Temporal.Instant.from(journey.position.recordedAt);
		const recordedMinute = toServiceMinute(serviceDate, recordedAt);
		if (!isSmallint(recordedMinute)) continue;

		const calls = journey.calls ?? [];
		const headOrder = withCalls ? calls[0]?.stopOrder : undefined;
		if (!isJourneyActivityWriteDue(lastWrites.get(vehicleId), tripId, headOrder, recordedMinute)) continue;

		if (withCalls) for (const call of calls) addStop(call);
		else {
			addStop(calls[0]);
			addStop(calls.at(-1));
		}

		dueJourneys.push({
			journey,
			vehicleId,
			lineId,
			tripId,
			serviceDate,
			write: { tripId, headOrder, recordedMinute, recordedAtMs: recordedAt.epochMilliseconds },
		});
	}

	if (dueJourneys.length === 0) return;

	const stopIdOf = await importJourneyStops(network.id, [...stops.values()]);

	const inputs: RegisterJourneyActivityInput[] = dueJourneys.map(
		({ journey, vehicleId, lineId, tripId, serviceDate, write }) => {
			const calls = journey.calls ?? [];
			const firstCall = calls[0];
			const lastCall = calls.at(-1);
			const departure = firstCall ? toServiceMinute(serviceDate, firstCall.aimedTime) : null;
			const arrival = lastCall ? toServiceMinute(serviceDate, lastCall.aimedArrivalTime ?? lastCall.aimedTime) : null;
			const compactCalls = withCalls && calls.length > 0 ? toCompactCalls(calls, serviceDate, stopIdOf) : undefined;

			return {
				vehicle_id: vehicleId,
				line_id: lineId,
				service_date: serviceDate,
				trip_id: tripId,
				direction_id: journey.direction === undefined ? null : journey.direction === "OUTBOUND" ? 0 : 1,
				voiture_number: journey.voitureNumber ?? null,
				origin_stop_id: firstCall ? (stopIdOf(firstCall.stopRef, firstCall.stopName) ?? null) : null,
				departure_minute: departure !== null && isSmallint(departure) ? departure : null,
				terminus_stop_id: lastCall ? (stopIdOf(lastCall.stopRef, lastCall.stopName) ?? null) : null,
				arrival_minute: arrival !== null && isSmallint(arrival) ? arrival : null,
				recorded_minute: write.recordedMinute,
				gps: journey.position.type === "GPS",
				...(compactCalls ?? noCalls),
			};
		},
	);

	inputs.sort((a, b) => a.vehicle_id - b.vehicle_id || a.trip_id.localeCompare(b.trip_id));

	const registered = await executeRegistration(
		sql`SELECT register_journey_activities(${JSON.stringify(inputs)}::jsonb)`,
	);
	if (registered) {
		for (const { vehicleId, write } of dueJourneys) lastWrites.set(vehicleId, write);
	}
}
