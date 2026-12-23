import { combineDataSourceStatuses } from "@bus-tracker/contracts";
import { describe, expect, it } from "vitest";

import { assessDataSources } from "./data-source-health.js";

const now = Temporal.Instant.from("2026-12-22T12:00:00Z");
const longAgo = now.subtract({ hours: 24 });

const source = (
	staticStatus?: string,
	realtimeStatuses: (string | undefined)[] = [],
	minutesAgo = 1,
	providerId = "hdf",
) => ({
	providerId,
	lastSeenAt: now.subtract({ minutes: minutesAgo }),
	staticFeed: { href: "gtfs", ...(staticStatus && { health: { status: staticStatus } }) },
	realtimeFeeds: realtimeStatuses.map((status) => ({ href: "rt", ...(status && { health: { status } }) })),
});

const statusesOf = (sources: ReturnType<typeof source>[], listeningSince = longAgo) =>
	assessDataSources(sources, now, listeningSince).map(({ health }) => health.status);

describe("assessDataSources", () => {
	it.each([
		["OK", ["OK", "EMPTY"], "OK"],
		["OK", [], "OK"],
		["OK", ["OK", "UNAVAILABLE"], "DEGRADED"],
		["OK", ["FROZEN"], "DEGRADED"],
		["UPDATE_FAILED", ["OK"], "DEGRADED"],
		["EXPIRED", ["OK"], "DOWN"],
		["UNAVAILABLE", [], "DOWN"],
		[undefined, [], null],
		["OK", [undefined, "OK"], null],
		["OK", [undefined, "UNAVAILABLE"], "DEGRADED"],
		["UNAVAILABLE", [undefined], "DOWN"],
	])("rates a %s timetable with %j feeds as %s", (staticStatus, realtimeStatuses, expected) => {
		expect(statusesOf([source(staticStatus, realtimeStatuses)])).toEqual([expected]);
	});

	it("reports the sources of a silent provider as interrupted", () => {
		const [assessed] = assessDataSources([source("OK", ["OK"], 20)], now, longAgo);
		expect(assessed?.health.status).toBe("DOWN");
		expect(assessed?.health.interruptedSince?.equals(now.subtract({ minutes: 20 }))).toBe(true);
	});

	it("does not blame providers for the downtime of the server", () => {
		expect(statusesOf([source("OK", [], 120)], now.subtract({ minutes: 2 }))).toEqual(["OK"]);
	});

	it("never reports providers that do not publish feed health", () => {
		expect(statusesOf([source(undefined, [], 120)])).toEqual([null]);
	});

	it("ignores a source missing from the last inventory of its provider", () => {
		expect(statusesOf([source("OK"), source("UNAVAILABLE", [], 60), source("OK", [], 60, "idf")])).toEqual([
			"OK",
			null,
			"DOWN",
		]);
	});
});

describe("combineDataSourceStatuses", () => {
	it("ignores unknown statuses and only reports an outage when every source is down", () => {
		expect(combineDataSourceStatuses([])).toBeNull();
		expect(combineDataSourceStatuses([null])).toBeNull();
		expect(combineDataSourceStatuses(["OK", null])).toBe("OK");
		expect(combineDataSourceStatuses(["DOWN", "DOWN"])).toBe("DOWN");
		expect(combineDataSourceStatuses(["OK", "DOWN"])).toBe("DEGRADED");
	});
});
