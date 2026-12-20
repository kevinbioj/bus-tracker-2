import { describe, expect, it, vi } from "vitest";

import { fromServiceMinute, toServiceMinute } from "../utils/service-minutes.js";
import { toCompactCalls } from "./compact-calls.js";
import { isJourneyActivityWriteDue } from "./register-journey-activities.js";

vi.mock("../core/database/database.js", () => ({ database: {} }));

describe("isJourneyActivityWriteDue", () => {
	const lastWrite = { tripId: "T1", headOrder: 3, recordedMinute: 600, recordedAtMs: 0 };

	it("écrit la première observation d'un véhicule", () => {
		expect(isJourneyActivityWriteDue(undefined, "T1", 3, 600)).toBe(true);
	});

	it("écrit dès que le véhicule change de course", () => {
		expect(isJourneyActivityWriteDue(lastWrite, "T2", 3, 600)).toBe(true);
	});

	it("écrit dès qu'un arrêt est passé", () => {
		expect(isJourneyActivityWriteDue(lastWrite, "T1", 4, 600)).toBe(true);
	});

	it("n'écrit pas deux fois la même minute", () => {
		expect(isJourneyActivityWriteDue(lastWrite, "T1", 3, 600)).toBe(false);
		expect(isJourneyActivityWriteDue(lastWrite, "T1", 3, 601)).toBe(true);
	});
});

describe("service minutes", () => {
	it("compte les minutes depuis minuit UTC du jour de service, dans les deux sens", () => {
		expect(toServiceMinute("2026-12-19", "2026-12-19T10:05:00+01:00")).toBe(545);
		expect(toServiceMinute("2026-12-19", "2026-12-19T00:30:00+01:00")).toBe(-30);
		expect(toServiceMinute("2026-12-19", "2026-12-20T01:10:00+01:00")).toBe(1450);
		expect(fromServiceMinute("2026-12-19", 545).toString()).toBe("2026-12-19T09:05:00Z");
	});
});

describe("toCompactCalls", () => {
	const stopIds = new Map([
		["N:StopPoint:A", 11],
		["N:StopPoint:B", 12],
	]);
	const stopIdOf = (ref: string) => stopIds.get(ref);

	it("réduit les passages en tableaux de minutes et d'identifiants d'arrêts", () => {
		expect(
			toCompactCalls(
				[
					{
						aimedTime: "2026-12-19T10:05:00+01:00",
						expectedTime: "2026-12-19T10:06:30+01:00",
						stopRef: "N:StopPoint:A",
						stopName: "Mairie",
						stopOrder: 2,
						callStatus: "SCHEDULED",
					},
					{
						aimedTime: "2026-12-19T10:10:00+01:00",
						stopRef: "N:StopPoint:B",
						stopName: "Gare",
						stopOrder: 3,
						callStatus: "SKIPPED",
					},
				],
				"2026-12-19",
				stopIdOf,
			),
		).toEqual({
			call_orders: [2, 3],
			call_stop_ids: [11, 12],
			call_aimed_minutes: [545, 550],
			call_expected_minutes: [547, null],
			call_skipped_orders: [3],
		});
	});

	it("renonce aux passages qu'un smallint ne peut pas contenir", () => {
		expect(
			toCompactCalls(
				[
					{
						aimedTime: "2026-12-19T10:05:00+01:00",
						stopRef: "N:StopPoint:A",
						stopName: "Mairie",
						stopOrder: 40_000,
						callStatus: "SCHEDULED",
					},
				],
				"2026-12-19",
				stopIdOf,
			),
		).toBeUndefined();
	});
});
