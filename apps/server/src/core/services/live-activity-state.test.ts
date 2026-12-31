import type { VehicleJourneyCall } from "@bus-tracker/contracts";
import { describe, expect, it } from "vitest";

import type { DisposeableVehicleJourney } from "../journey.js";
import {
	buildLiveActivityState,
	completePassedCalls,
	type LiveActivityState,
	planPush,
} from "./live-activity-state.js";

const NOW = Date.parse("2026-12-25T14:00:00+01:00");
const line = {
	number: "Métro",
	girouetteNumber: "M",
	cartridgeHref: null,
	color: "E30613",
	textColor: null,
	type: "SUBWAY",
};

const at = (minutes: number) =>
	Temporal.Instant.fromEpochMilliseconds(NOW + minutes * 60_000)
		.toZonedDateTimeISO("Europe/Paris")
		.toString({ timeZoneName: "never" });

const call = (stopName: string, minutes: number, extra: Partial<VehicleJourneyCall> = {}): VehicleJourneyCall => ({
	stopName,
	stopRef: `NET:StopPoint:${stopName}`,
	stopOrder: 0,
	aimedTime: at(minutes),
	callStatus: "SCHEDULED",
	...extra,
});

const journey = (calls: VehicleJourneyCall[], extra: Partial<DisposeableVehicleJourney> = {}) =>
	({ id: "journey", networkId: 1, calls, position: { recordedAt: at(0) }, ...extra }) as DisposeableVehicleJourney;

const build = (calls: VehicleJourneyCall[], extra?: Partial<DisposeableVehicleJourney>, nowMs = NOW) =>
	buildLiveActivityState(journey(calls, extra), { line, vehicleType: "TRAMWAY", nowMs });

describe("buildLiveActivityState", () => {
	it("keeps the next three stops and the terminus, and counts those in between", () => {
		const state = build([call("A", 1), call("B", 3), call("C", 5), call("D", 7), call("E", 9), call("F", 11)]);
		expect(state.stops.map(({ name }) => name)).toEqual(["A", "B", "C", "F"]);
		expect(state.hiddenStopCount).toBe(2);
		expect(state).toMatchObject({ line: { number: "M", color: "E30613" }, destination: "F", isOver: false });
	});

	it("shows every stop once they fit", () => {
		expect(build([call("E", 1)])).toMatchObject({ stops: [{ name: "E" }], hiddenStopCount: 0 });
		const state = build([call("A", 1), call("B", 3), call("C", 5), call("D", 7)]);
		expect(state.stops.map(({ name }) => name)).toEqual(["A", "B", "C", "D"]);
		expect(state.hiddenStopCount).toBe(0);
	});

	it("ignores skipped stops", () => {
		const state = build([call("A", 1, { callStatus: "SKIPPED" }), call("B", 3), call("C", 5)]);
		expect(state.stops.map(({ name }) => name)).toEqual(["B", "C"]);
	});

	it("shows the expected time, local to the stop, with the delay", () => {
		const state = build([call("A", 1, { expectedTime: at(4) }), call("B", 9)]);
		expect(state.stops[0]).toMatchObject({ localTime: "14:04", time: NOW / 1000 + 240, isRealtime: true });
		expect(state.delay).toBe(3);
	});

	it("has no delay for an added journey", () => {
		expect(build([call("A", 1, { expectedTime: at(4) }), call("B", 9)], { isAdded: true }).delay).toBeUndefined();
	});

	it("shows the arrival where a dwell is planned, then the departure once at the stop", () => {
		const calls = [call("A", 5, { aimedArrivalTime: at(2) }), call("B", 9)];
		expect(build(calls)).toMatchObject({ isAtStop: false, stops: [{ localTime: "14:02" }, {}] });
		expect(build(calls, {}, NOW + 3 * 60_000)).toMatchObject({ isAtStop: true, stops: [{ localTime: "14:05" }, {}] });
	});

	it("stays at the stop past its departure, until the next one takes over", () => {
		const late = NOW + 6 * 60_000;
		const dwelling = [call("A", 5, { aimedArrivalTime: at(2) }), call("B", 9)];
		const previous = build(dwelling, {}, NOW + 3 * 60_000);
		expect(build(dwelling, {}, late).isAtStop).toBe(true);

		const stateOf = (calls: VehicleJourneyCall[], nowMs: number) =>
			buildLiveActivityState(journey(calls), { nowMs, previous }).isAtStop;
		const withoutArrival = [call("A", 5, { aimedArrivalTime: at(2), expectedTime: at(5) }), call("B", 9)];
		expect(stateOf(withoutArrival, late)).toBe(true);
		expect(build(withoutArrival, {}, late).isAtStop).toBe(false);
		expect(stateOf(withoutArrival, NOW)).toBe(false);
		expect(stateOf([call("B", 5), call("C", 9)], late)).toBe(false);
		const postponed = [call("A", 5, { aimedArrivalTime: at(2), expectedArrivalTime: at(8), expectedTime: at(10) })];
		expect(stateOf(postponed, late)).toBe(false);
	});

	it("shows the departure when only the realtime arrival differs", () => {
		const early = { aimedArrivalTime: at(5), expectedArrivalTime: at(2), expectedTime: at(5) };
		const state = build([call("A", 5, early), call("B", 9)]);
		expect(state).toMatchObject({ isAtStop: false, stops: [{ localTime: "14:05" }, {}] });
		expect(state.delay).toBeUndefined();
	});

	it("completes the last stops with those already served", () => {
		const passedCalls = [call("W", -8), call("X", -6), call("Y", -4, { callStatus: "SKIPPED" }), call("Z", -2)];
		const passedNames = (calls: VehicleJourneyCall[]) =>
			build(calls, { passedCalls }).passedStops.map(({ name }) => name);
		expect(passedNames([call("A", 1)])).toEqual(["X", "Z"]);
		expect(passedNames([call("A", 1), call("B", 3)])).toEqual(["Z"]);
		expect(passedNames([call("A", 1), call("B", 3), call("C", 5)])).toEqual([]);
		expect(build([call("A", 1)]).passedStops).toEqual([]);
	});

	it("tells whether the first stop shown is the origin", () => {
		const startsAtOrigin = (passed: number, isScheduleKnown: boolean, firstOrder = 1) => {
			const calls = Array.from({ length: 4 }, (_, index) => call(`${index}`, index, { stopOrder: firstOrder + index }));
			const extra = { passedCalls: calls.slice(0, passed) };
			return buildLiveActivityState(journey(calls.slice(passed), extra), { nowMs: NOW, isScheduleKnown })
				.startsAtOrigin;
		};
		expect(startsAtOrigin(0, true)).toBe(true);
		expect(startsAtOrigin(1, true)).toBe(false);
		expect(startsAtOrigin(2, true)).toBe(false);
		expect(startsAtOrigin(0, false)).toBe(false);
		expect(startsAtOrigin(0, false, 0)).toBe(true);
		const [origin, terminus] = [call("A", -3, { stopOrder: 1 }), call("B", 2, { stopOrder: 2 })];
		const twoStops = journey([terminus], { passedCalls: [origin] });
		expect(buildLiveActivityState(twoStops, { nowMs: NOW, isScheduleKnown: true }).startsAtOrigin).toBe(true);
	});

	it("carries the vehicle and voiture numbers", () => {
		const state = build([call("A", 1)], { vehicle: { number: "6234" }, voitureNumber: "06-12" });
		expect(state).toMatchObject({ vehicleNumber: "6234", vehicleType: "TRAMWAY", voitureNumber: "06-12" });
	});

	it("tells when the vehicle left its last stop", () => {
		const passedCalls = [call("Y", -4), call("Z", -2, { expectedTime: at(-1) })];
		expect(build([call("A", 1), call("B", 3)], { passedCalls }).departedAt).toBe(NOW / 1000 - 60);
	});
});

describe("completePassedCalls", () => {
	const ordered = (stopName: string, stopOrder: number, extra: Partial<VehicleJourneyCall> = {}) =>
		call(stopName, stopOrder, { stopOrder, ...extra });
	const schedule = [ordered("A", 0), ordered("B", 1), ordered("C", 2), ordered("D", 3)];

	it("fills the gaps of the realtime with the schedule", () => {
		const passedCalls = [ordered("B", 1, { expectedTime: at(4) })];
		const passed = completePassedCalls(journey([ordered("C", 2), ordered("D", 3)], { passedCalls }), schedule);
		expect(passed.map(({ stopName, expectedTime }) => [stopName, expectedTime])).toEqual([
			["A", undefined],
			["B", at(4)],
		]);
	});

	it("keeps what is known without a schedule", () => {
		const passedCalls = [ordered("B", 1)];
		expect(completePassedCalls(journey([ordered("C", 2)], { passedCalls }), [])).toEqual(passedCalls);
		expect(completePassedCalls(journey([]), schedule)).toEqual([]);
	});
});

describe("planPush", () => {
	const state = build([call("A", 1), call("B", 3), call("C", 5)]);
	const sent = { sent: state, sentAt: NOW, seenAt: NOW };

	it("announces a new stop at once", () => {
		const next = build([call("B", 3), call("C", 5)]);
		expect(planPush(sent, next, NOW + 5_000)).toMatchObject({ priority: 10, aps: { event: "update" } });
	});

	it("announces an imminent departure at once", () => {
		const calls = [call("A", 5, { aimedArrivalTime: at(2) }), call("B", 9)];
		const [waiting, leaving] = [3, 4.5].map((minutes) => build(calls, {}, NOW + minutes * 60_000)) as [
			LiveActivityState,
			LiveActivityState,
		];
		expect([waiting.isImminent, leaving.isImminent]).toEqual([false, true]);
		expect(build([call("A", 0.5), call("B", 9)]).isImminent).toBe(false);
		expect(planPush({ sent: waiting, sentAt: NOW, seenAt: NOW }, leaving, NOW + 5_000)).toMatchObject({ priority: 10 });
	});

	it("spaces out the other changes", () => {
		const late = build([call("A", 1, { expectedTime: at(3) }), call("B", 3), call("C", 5)]);
		expect(planPush(sent, late, NOW + 5_000)).toBeUndefined();
		expect(planPush(sent, late, NOW + 20_000)).toMatchObject({ priority: 5 });
	});

	it("confirms an unchanged state before the app deems it stale", () => {
		expect(planPush(sent, state, NOW + 60_000)).toBeUndefined();
		expect(planPush(sent, state, NOW + 120_000)).toMatchObject({ priority: 5 });
	});

	it("refreshes the reading time every minute", () => {
		const position = { recordedAt: at(1) } as DisposeableVehicleJourney["position"];
		const next = build([call("A", 1), call("B", 3), call("C", 5)], { position });
		expect(next.recordedAt).toBe(NOW / 1000 + 60);
		expect(planPush(sent, next, NOW + 40_000)).toBeUndefined();
		expect(planPush(sent, next, NOW + 60_000)).toMatchObject({ priority: 5 });
	});

	it("ends the activity only once the journey has been missing for a while", () => {
		expect(planPush(sent, undefined, NOW + 60_000)).toBeUndefined();
		expect(planPush(sent, undefined, NOW + 180_000)).toMatchObject({
			aps: { event: "end", "content-state": { isOver: true, stops: [], destination: "C" } },
		});
	});
});
