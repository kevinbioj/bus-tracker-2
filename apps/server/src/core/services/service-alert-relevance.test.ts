import { describe, expect, it } from "vitest";

import { type AlertScope, compareByRelevance, relevanceOf } from "./service-alert-relevance.js";

const now = Date.parse("2026-12-28T10:00:00Z");
const fromNow = (hours: number) => new Date(now + hours * 3_600_000).toISOString();
const daysAgo = (days: number) => [{ start: fromNow(-24 * days) }];

type Alert = Parameters<typeof relevanceOf>[0];
const rank = (alert: Partial<Alert>, ...scopes: AlertScope[]) =>
	relevanceOf({ activePeriods: [], ...alert }, scopes.length > 0 ? scopes : ["LINE"], now);

describe("relevanceOf", () => {
	it("ranks an interruption above a detour, and a detour above a mere notice", () => {
		expect(rank({ effect: "NO_SERVICE" })).toBeGreaterThan(rank({ effect: "DETOUR" }));
		expect(rank({ effect: "DETOUR" })).toBeGreaterThan(rank({ effect: "NO_EFFECT" }));
	});

	it("does not bury an alert whose effect is not told", () => {
		const brokenLift = rank({ effect: "ACCESSIBILITY_ISSUE", severity: "WARNING" });
		expect(rank({})).toBeGreaterThan(brokenLift);
		expect(rank({ effect: "UNKNOWN_EFFECT", severity: "SEVERE" })).toBeGreaterThan(rank({ effect: "DETOUR" }));
	});

	it("does not mistake an unserved stop for an interrupted line", () => {
		const unservedStop = { effect: "NO_SERVICE", severity: "SEVERE" } as const;
		expect(rank(unservedStop, "STOP_OF_LINE")).toBeLessThan(rank({ effect: "REDUCED_SERVICE" }));
		expect(rank(unservedStop, "STOP")).toBeGreaterThan(rank({ effect: "REDUCED_SERVICE" }));
	});

	it("keeps the widest scope when several entities match", () => {
		const alert = { effect: "NO_SERVICE" } as const;
		expect(rank(alert, "STOP_OF_LINE", "LINE")).toBe(rank(alert, "LINE"));
	});

	it("prefers what targets the journey itself", () => {
		const alert = { effect: "SIGNIFICANT_DELAYS" } as const;
		expect(rank(alert, "JOURNEY")).toBeGreaterThan(rank(alert, "LINE"));
		expect(rank(alert, "LINE")).toBeGreaterThan(rank(alert, "NETWORK"));
	});

	it("prefers a recent alert to one regulars have known for months", () => {
		expect(rank({ effect: "MODIFIED_SERVICE", activePeriods: daysAgo(0.1) })).toBeGreaterThan(
			rank({ effect: "DETOUR", activePeriods: daysAgo(200) }),
		);
	});

	it("lowers an alert whose impact is yet to come, and more so once it is over", () => {
		const during = (start: number, end: number) =>
			rank({ effect: "NO_SERVICE", impactPeriods: [{ start: fromNow(start), end: fromNow(end) }] });
		const ranks = [during(-1, 1), during(12, 14), during(72, 74), during(400, 402), during(-3, -1)];
		expect(ranks).toEqual(ranks.toSorted((a, b) => b - a));
		expect(new Set(ranks).size).toBe(ranks.length);
		expect(ranks[0]).toBe(rank({ effect: "NO_SERVICE" }));
	});

	it("only looks at the nearest of several impact periods", () => {
		const past = { start: fromNow(-30), end: fromNow(-20) };
		const current = { end: fromNow(2) };
		expect(rank({ effect: "DETOUR", impactPeriods: [past, current] })).toBe(rank({ effect: "DETOUR" }));
	});
});

describe("compareByRelevance", () => {
	it("breaks ties with the most recent alert, undated ones last", () => {
		const alerts = [
			{ id: "undated", relevance: 50, activePeriods: [] },
			{ id: "old", relevance: 50, activePeriods: daysAgo(10) },
			{ id: "relevant", relevance: 60, activePeriods: daysAgo(90) },
			{ id: "recent", relevance: 50, activePeriods: daysAgo(2) },
		];
		expect(alerts.sort(compareByRelevance).map(({ id }) => id)).toEqual(["relevant", "recent", "old", "undated"]);
	});
});
