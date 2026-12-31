import type { VehicleJourneyCall } from "@bus-tracker/contracts";
import { whenConnected } from "@bus-tracker/redis";
import { eq } from "drizzle-orm";
import { z } from "zod";

import { useCache } from "../../utils/use-cache.js";
import { type ApnsClient, createApnsClient } from "../apns.js";
import { database } from "../database/database.js";
import { vehiclesTable } from "../database/schema.js";
import type { DisposeableVehicleJourney } from "../journey.js";
import { redis } from "../redis.js";
import { getJourney } from "../store/journey-store.js";
import { findScheduledJourney } from "./journey-calls-service.js";
import { findLineDetails } from "./line-details-service.js";
import {
	buildLiveActivityState,
	completePassedCalls,
	type LiveActivityState,
	type PushedState,
	planPush,
} from "./live-activity-state.js";
import { resolveStop } from "./stop-area-service.js";

const IOS_BUNDLE_ID = "fr.kevinbioj.bustracker";
const REDIS_KEY = "live-activities";
const TICK_INTERVAL_MS = 5_000;
const RETRY_DELAY_MS = 30_000;

const MAX_AGE_MS = 8 * 60 * 60_000;
const MAX_ACTIVITIES = 5_000;

const storedSchema = z.object({ journeyId: z.string(), registeredAt: z.number() });

type LiveActivity = PushedState & {
	journeyId: string;
	registeredAt: number;
	retryAt: number;
	isSending: boolean;
	schedule?: { journey: string; calls?: VehicleJourneyCall[]; retryAt: number };
};

const vehicleTypeCache = useCache<string | null>(600_000, 1_024);

const activities = new Map<string, LiveActivity>();

function createClient(): ApnsClient | undefined {
	const { APNS_KEY, APNS_KEY_ID, APNS_TEAM_ID } = process.env;
	if (!APNS_KEY || !APNS_KEY_ID || !APNS_TEAM_ID) return undefined;
	try {
		const key = Buffer.from(APNS_KEY, "base64").toString("utf8");
		return createApnsClient({ key, keyId: APNS_KEY_ID, teamId: APNS_TEAM_ID }, IOS_BUNDLE_ID);
	} catch (error) {
		console.error("✘ APNS_KEY is not a valid base64-encoded .p8 key:", error instanceof Error ? error.message : error);
		return undefined;
	}
}

const apns = createClient();

export const canPushLiveActivities = apns !== undefined;

async function findVehicleType(vehicleId: number) {
	const type = await vehicleTypeCache.getOrLoad(String(vehicleId), async () => {
		const [vehicle] = await database
			.select({ type: vehiclesTable.type })
			.from(vehiclesTable)
			.where(eq(vehiclesTable.id, vehicleId));
		return vehicle?.type ?? null;
	});
	return type ?? undefined;
}

async function findScheduledCalls(activity: LiveActivity, journey: DisposeableVehicleJourney, nowMs: number) {
	const { journeyRef, serviceDate, isAdded } = journey;
	const stopRef = journey.calls?.[0]?.stopRef;
	if (isAdded || journeyRef === undefined || serviceDate === undefined || stopRef === undefined) return [];

	const key = `${serviceDate}|${journeyRef}`;
	const known = activity.schedule;
	if (known?.journey === key && (known.calls !== undefined || nowMs < known.retryAt)) return known.calls ?? [];

	let calls: VehicleJourneyCall[] | undefined;
	try {
		const stop = await resolveStop(stopRef);
		if (stop !== undefined) {
			calls = (await findScheduledJourney(stop.stopArea.providerId, { journeyRef, serviceDate }))?.calls ?? [];
		}
	} catch {}
	activity.schedule = { journey: key, calls, retryAt: nowMs + RETRY_DELAY_MS };
	return calls ?? [];
}

async function refresh(client: ApnsClient, token: string, activity: LiveActivity) {
	const nowMs = Date.now();
	if (nowMs - activity.registeredAt > MAX_AGE_MS) return unregisterLiveActivity(token);

	const journey = getJourney(activity.journeyId);
	let state: LiveActivityState | undefined;
	if (journey !== undefined) {
		activity.seenAt = nowMs;
		const line = journey.lineId !== undefined ? await findLineDetails(journey.lineId) : undefined;
		const vehicleType = journey.vehicle?.id !== undefined ? await findVehicleType(journey.vehicle.id) : undefined;
		const scheduledCalls = await findScheduledCalls(activity, journey, nowMs);
		const passedCalls = completePassedCalls(journey, scheduledCalls);
		state = buildLiveActivityState(
			{ ...journey, passedCalls },
			{ line, vehicleType, nowMs, isScheduleKnown: scheduledCalls.length > 0, previous: activity.sent },
		);
	}

	const push = planPush(activity, state, nowMs);
	if (push === undefined || nowMs < activity.retryAt) return;

	const result = await client.send(token, push);
	if (result === "failed") {
		activity.retryAt = nowMs + RETRY_DELAY_MS;
	} else if (result === "rejected" || state === undefined) {
		unregisterLiveActivity(token);
	} else {
		activity.sent = state;
		activity.sentAt = nowMs;
	}
}

function tick(client: ApnsClient) {
	for (const [token, activity] of activities) {
		if (activity.isSending) continue;
		activity.isSending = true;
		refresh(client, token, activity)
			.catch((error) => console.error("✘ Failed to refresh a live activity:", error))
			.finally(() => {
				activity.isSending = false;
			});
	}
}

const persist = (command: "HSET" | "HDEL", ...values: string[]) => {
	if (redis.connected) void redis.send(command, [REDIS_KEY, ...values]).catch(() => void 0);
};

function track(token: string, journeyId: string, registeredAt: number) {
	activities.set(token, { journeyId, registeredAt, seenAt: Date.now(), sentAt: 0, retryAt: 0, isSending: false });
}

export function registerLiveActivity(token: string, journeyId: string) {
	if (activities.get(token)?.journeyId === journeyId) return true;
	if (!activities.has(token) && activities.size >= MAX_ACTIVITIES) return false;
	const registeredAt = Date.now();
	track(token, journeyId, registeredAt);
	persist("HSET", token, JSON.stringify({ journeyId, registeredAt }));
	return true;
}

export function unregisterLiveActivity(token: string) {
	apns?.forget(token);
	if (activities.delete(token)) persist("HDEL", token);
}

async function restoreLiveActivities() {
	await whenConnected(redis);
	for (const [token, raw] of Object.entries(await redis.hgetall(REDIS_KEY))) {
		if (activities.has(token)) continue;
		let stored: z.infer<typeof storedSchema> | undefined;
		try {
			stored = storedSchema.parse(JSON.parse(raw));
		} catch {}
		if (stored === undefined || Date.now() - stored.registeredAt > MAX_AGE_MS) persist("HDEL", token);
		else track(token, stored.journeyId, stored.registeredAt);
	}
}

export function startLiveActivityPushes() {
	if (apns === undefined) {
		console.warn("⚠ APNS_KEY, APNS_KEY_ID or APNS_TEAM_ID is missing: iOS live activities will not be updated.");
		return;
	}
	restoreLiveActivities().catch((error) => console.error("✘ Failed to restore live activities:", error));
	setInterval(tick, TICK_INTERVAL_MS, apns).unref();
}
