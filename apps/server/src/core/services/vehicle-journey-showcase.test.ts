import { describe, expect, it, vi } from "vitest";

import type { DisposeableVehicleJourney } from "../journey.js";

vi.mock("../database/database.js", () => ({ database: {} }));
vi.mock("./stop-area-service.js", () => ({ findStopAreaOfStopPoint: vi.fn() }));

const { isNearShowcaseOrigin, pickUpcomingCalls, scoreShowcaseCandidate, scoreShowcaseDetails } = await import(
	"./vehicle-journey-showcase.js"
);

const now = Temporal.Instant.from("2026-11-19T09:00:00Z");

const call = (stopRef: string, expectedTime?: string) => ({
	aimedTime: "2026-11-19T09:05:00Z",
	expectedTime,
	stopRef,
	stopName: stopRef,
	stopOrder: 1,
	callStatus: "SCHEDULED" as const,
});

const journey = (overrides: Partial<DisposeableVehicleJourney> = {}): DisposeableVehicleJourney =>
	({
		id: "ASTUCE:TCAR:1",
		countryCode: "FR",
		networkId: 1,
		lineId: 10,
		vehicle: { id: 100, number: "5201" },
		calls: [call("A"), call("B"), call("C")],
		position: {
			latitude: 49.44,
			longitude: 1.09,
			atStop: false,
			type: "GPS",
			recordedAt: "2026-11-19T08:59:30Z",
		},
		updatedAt: "2026-11-19T08:59:30Z",
		...overrides,
	}) as DisposeableVehicleJourney;

describe("scoreShowcaseCandidate", () => {
	it("rejects journeys whose popup would be incomplete", () => {
		expect(scoreShowcaseCandidate(journey({ lineId: undefined }), now)).toBeUndefined();
		expect(scoreShowcaseCandidate(journey({ calls: [call("A")] }), now)).toBeUndefined();
	});

	it("prefers GPS positions and known vehicles without requiring them", () => {
		const computed = journey();
		computed.position = { ...computed.position, type: "COMPUTED" };
		const gps = scoreShowcaseCandidate(journey({ vehicle: undefined }), now)!;
		expect(scoreShowcaseCandidate(computed, now)).toBeDefined();
		expect(scoreShowcaseCandidate(computed, now)!).toBeLessThan(gps);
		expect(scoreShowcaseCandidate(journey({ vehicle: { number: "5201" } }), now)!).toBeGreaterThan(gps);
	});

	it("rejects stale positions", () => {
		const stale = journey();
		stale.position = { ...stale.position, recordedAt: "2026-11-19T08:55:00Z" };
		expect(scoreShowcaseCandidate(stale, now)).toBeUndefined();
	});

	it("favours journeys carrying more information", () => {
		const bare = scoreShowcaseCandidate(journey(), now);
		const rich = scoreShowcaseCandidate(
			journey({
				occupancy: "LOW",
				wheelchairAccessible: true,
				bikesAllowed: false,
				calls: [call("A", "2026-11-19T09:06:00Z"), call("B"), call("C")],
			}),
			now,
		);
		expect(rich!).toBeGreaterThan(bare!);
	});
});

describe("scoreShowcaseDetails", () => {
	it("counts known air conditioning and network logos", () => {
		const none = scoreShowcaseDetails({ airConditioning: undefined, hasNetworkLogo: false });
		const logo = scoreShowcaseDetails({ airConditioning: "ABSENT", hasNetworkLogo: true });
		const logoAndAirConditioning = scoreShowcaseDetails({ airConditioning: "PRESENT", hasNetworkLogo: true });
		expect(logo).toBeGreaterThan(none);
		expect(logoAndAirConditioning).toBeGreaterThan(logo);
	});
});

describe("pickUpcomingCalls", () => {
	const timedCall = (stopRef: string, time: string, callStatus: "SCHEDULED" | "SKIPPED" = "SCHEDULED") => ({
		...call(stopRef),
		aimedTime: time,
		callStatus,
	});

	it("keeps the calls the vehicle will reach in more than 90 seconds", () => {
		const calls = pickUpcomingCalls(
			journey({
				calls: [
					timedCall("passed", "2026-11-19T08:58:00Z"),
					timedCall("imminent", "2026-11-19T09:01:00Z"),
					timedCall("skipped", "2026-11-19T09:03:00Z", "SKIPPED"),
					timedCall("next", "2026-11-19T09:04:00Z"),
					timedCall("later", "2026-11-19T09:06:00Z"),
				],
			}),
			now,
		);
		expect(calls.map((call) => call.stopRef)).toEqual(["next", "later"]);
	});

	it("prefers the expected time over the aimed one", () => {
		const late = { ...timedCall("late", "2026-11-19T09:01:00Z"), expectedTime: "2026-11-19T09:05:00Z" };
		expect(pickUpcomingCalls(journey({ calls: [late] }), now).map((call) => call.stopRef)).toEqual(["late"]);
	});
});

describe("isNearShowcaseOrigin", () => {
	const rouen = { latitude: 49.4431, longitude: 1.0993 };

	it("keeps vehicles within 10 km of the user", () => {
		expect(isNearShowcaseOrigin({ latitude: 49.3806, longitude: 1.0237 }, rouen)).toBe(true);
	});

	it("rejects vehicles farther away", () => {
		expect(isNearShowcaseOrigin({ latitude: 49.4944, longitude: 0.1079 }, rouen)).toBe(false);
	});
});
