import type { VehicleJourneyCall } from "@bus-tracker/contracts";

import type { LiveActivityPush } from "../apns.js";
import { type DisposeableVehicleJourney, effectiveTime } from "../journey.js";

const SHOWN_STOPS = 4;
const MIN_SHOWN_STOPS = 3;
const JOURNEY_GRACE_MS = 3 * 60_000;
const MIN_INTERVAL_MS = 20_000;
const RECORD_INTERVAL_MS = 60_000;
const HEARTBEAT_MS = 120_000;
const STALE_AFTER_S = 300;
const DISMISS_AFTER_S = 300;
const IMMINENT_S = 60;

type LineStyle = {
	number: string;
	girouetteNumber: string | null;
	cartridgeHref: string | null;
	color: string | null;
	textColor: string | null;
	type: string | null;
};

type LiveActivityLine = {
	number: string;
	cartridgeHref?: string;
	color?: string;
	textColor?: string;
	type?: string;
};

type LiveActivityStop = {
	name: string;
	platform?: string;
	time: number;
	localTime: string;
	isRealtime: boolean;
};

export type LiveActivityState = {
	line?: LiveActivityLine;
	destination?: string;
	vehicleNumber?: string;
	vehicleType?: string;
	missionCode?: string;
	voitureNumber?: string;
	delay?: number;
	departedAt?: number;
	recordedAt?: number;
	passedStops: LiveActivityStop[];
	stops: LiveActivityStop[];
	hiddenStopCount: number;
	startsAtOrigin: boolean;
	isAtStop: boolean;
	isImminent: boolean;
	isOver: boolean;
};

type Time = Pick<VehicleJourneyCall, "aimedTime" | "expectedTime">;

const secondsOf = (time: Time) => Math.floor(Date.parse(effectiveTime(time)) / 1000);

function arrivalOf(call: VehicleJourneyCall): Time | undefined {
	const { aimedArrivalTime, expectedArrivalTime } = call;
	if (aimedArrivalTime === undefined) return undefined;
	if ((expectedArrivalTime === undefined) !== (call.expectedTime === undefined)) return undefined;
	const arrival = { aimedTime: aimedArrivalTime, expectedTime: expectedArrivalTime };
	return Date.parse(effectiveTime(arrival)) <= Date.parse(effectiveTime(call)) ? arrival : undefined;
}

const hasPlannedDwell = ({ aimedArrivalTime, aimedTime }: VehicleJourneyCall) =>
	aimedArrivalTime !== undefined && Date.parse(aimedArrivalTime) !== Date.parse(aimedTime);

function displayedTimeOf(call: VehicleJourneyCall, nowMs: number): Time {
	const arrival = hasPlannedDwell(call) ? arrivalOf(call) : undefined;
	return arrival !== undefined && nowMs < Date.parse(effectiveTime(arrival)) ? arrival : call;
}

function isStopped(call: VehicleJourneyCall, previous: LiveActivityState | undefined, nowMs: number) {
	const departureMs = Date.parse(effectiveTime(call));
	const arrival = arrivalOf(call);
	if (arrival !== undefined) {
		const arrivalMs = Date.parse(effectiveTime(arrival));
		return arrivalMs < departureMs && arrivalMs <= nowMs;
	}
	return departureMs <= nowMs && previous?.isAtStop === true && previous.stops[0]?.name === call.stopName;
}

function delayOf(call: VehicleJourneyCall, nowMs: number) {
	const { aimedTime, expectedTime } = displayedTimeOf(call, nowMs);
	if (call.callStatus !== "SCHEDULED" || expectedTime === undefined) return undefined;
	return Math.trunc((Date.parse(expectedTime) - Date.parse(aimedTime)) / 60_000) || undefined;
}

export function completePassedCalls(journey: DisposeableVehicleJourney, scheduledCalls: VehicleJourneyCall[]) {
	const nextOrder = journey.calls?.[0]?.stopOrder;
	const passedCalls = journey.passedCalls ?? [];
	if (nextOrder === undefined) return passedCalls;
	const knownOrders = new Set(passedCalls.map(({ stopOrder }) => stopOrder));
	return [...passedCalls, ...scheduledCalls.filter(({ stopOrder }) => !knownOrders.has(stopOrder))]
		.filter(({ stopOrder }) => stopOrder < nextOrder)
		.sort((a, b) => a.stopOrder - b.stopOrder);
}

const stopOf = (call: VehicleJourneyCall, time: Time): LiveActivityStop => ({
	name: call.stopName,
	platform: call.platformName,
	time: secondsOf(time),
	localTime: effectiveTime(time).slice(11, 16),
	isRealtime: time.expectedTime !== undefined,
});

type LiveActivityContext = {
	line?: LineStyle;
	vehicleType?: string;
	nowMs: number;
	isScheduleKnown?: boolean;
	previous?: LiveActivityState;
};

export function buildLiveActivityState(
	journey: DisposeableVehicleJourney,
	{ line, vehicleType, nowMs, isScheduleKnown = false, previous }: LiveActivityContext,
): LiveActivityState {
	const calls = (journey.calls ?? []).filter(({ callStatus }) => callStatus !== "SKIPPED");
	const shownCalls = calls.length > SHOWN_STOPS ? [...calls.slice(0, SHOWN_STOPS - 1), calls.at(-1)!] : calls;
	const [next] = calls;
	const passedCalls = (journey.passedCalls ?? []).filter(({ callStatus }) => callStatus !== "SKIPPED");
	const lastPassed = passedCalls.at(-1);
	const missingStops = Math.max(0, MIN_SHOWN_STOPS - shownCalls.length);
	const isAtStop = next !== undefined && isStopped(next, previous, nowMs);
	const shownPassedCalls = missingStops > 0 ? passedCalls.slice(-missingStops) : [];
	const firstShown = shownPassedCalls[0] ?? next;
	const firstKnown = passedCalls[0] ?? next;

	return {
		line:
			line !== undefined
				? {
						number: line.girouetteNumber ?? line.number,
						cartridgeHref: line.cartridgeHref ?? undefined,
						color: line.color ?? undefined,
						textColor: line.textColor ?? undefined,
						type: line.type ?? undefined,
					}
				: undefined,
		destination: journey.destination ?? journey.calls?.at(-1)?.stopName,
		vehicleNumber: journey.vehicle?.number,
		vehicleType,
		missionCode: journey.missionCode,
		voitureNumber: journey.voitureNumber,
		delay: next !== undefined && !journey.isAdded ? delayOf(next, nowMs) : undefined,
		departedAt: lastPassed !== undefined ? secondsOf(lastPassed) : undefined,
		recordedAt: Math.floor(Date.parse(journey.position.recordedAt) / 1000),
		passedStops: shownPassedCalls.map((call) => stopOf(call, call)),
		stops: shownCalls.map((call) => stopOf(call, displayedTimeOf(call, nowMs))),
		hiddenStopCount: calls.length - shownCalls.length,
		startsAtOrigin:
			firstShown !== undefined && firstShown === firstKnown && (isScheduleKnown || firstShown.stopOrder === 0),
		isAtStop,
		isImminent: isAtStop && secondsOf(next) - nowMs / 1000 < IMMINENT_S,
		isOver: false,
	};
}

export type PushedState = {
	seenAt: number;
	sentAt: number;
	sent?: LiveActivityState;
};

const UNSTABLE_KEYS = new Set(["time", "departedAt", "recordedAt"]);

const fingerprintOf = (state: LiveActivityState) =>
	JSON.stringify(state, (key, value) => (UNSTABLE_KEYS.has(key) ? undefined : value));

const nextStopOf = ({ stops: [next], isAtStop, isImminent }: LiveActivityState) =>
	`${next?.name}|${isAtStop}|${isImminent}`;

export function planPush(
	activity: PushedState,
	state: LiveActivityState | undefined,
	nowMs: number,
): LiveActivityPush | undefined {
	const now = Math.floor(nowMs / 1000);

	if (state === undefined) {
		if (nowMs - activity.seenAt < JOURNEY_GRACE_MS) return undefined;
		const over: LiveActivityState = {
			...activity.sent,
			delay: undefined,
			departedAt: undefined,
			passedStops: [],
			stops: [],
			hiddenStopCount: 0,
			startsAtOrigin: false,
			isAtStop: false,
			isImminent: false,
			isOver: true,
		};
		return {
			priority: 10,
			aps: { timestamp: now, event: "end", "content-state": over, "dismissal-date": now + DISMISS_AFTER_S },
		};
	}

	const { sent, sentAt } = activity;
	const isNewStop = sent === undefined || nextStopOf(sent) !== nextStopOf(state);
	const hasChanged = isNewStop || fingerprintOf(sent) !== fingerprintOf(state);
	const isNewRecord = sent?.recordedAt !== state.recordedAt;
	const interval = hasChanged ? MIN_INTERVAL_MS : isNewRecord ? RECORD_INTERVAL_MS : HEARTBEAT_MS;
	if (!isNewStop && nowMs - sentAt < interval) return undefined;

	return {
		priority: isNewStop ? 10 : 5,
		aps: { timestamp: now, event: "update", "content-state": state, "stale-date": now + STALE_AFTER_S },
	};
}
