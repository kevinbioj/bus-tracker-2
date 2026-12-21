import { describe, expect, it, vi } from "vitest";

import type { StopArea } from "./stop-area-service.js";

vi.mock("../redis.js", () => ({ redis: { connected: false } }));
vi.mock("./stop-area-service.js", () => ({ onStopAreasInvalidated: vi.fn() }));

const { buildStopSearchIndex, searchIndexedStopAreas } = await import("./stop-search-service.js");

const stopArea = (ref: string, name: string, networkId: number, lineRefs: string[] = []): StopArea => ({
	ref,
	name,
	latitude: 49.44,
	longitude: 1.09,
	networkRef: ref.split(":")[0]!,
	stopRefs: [],
	providerId: "rouen",
	sourceId: "tcar",
	lineRefs,
	updatedAt: "2026-11-18T08:00:00Z",
	mode: "BUS",
	networkId,
	networkIds: [networkId],
});

const index = buildStopSearchIndex([
	stopArea("ASTUCE:StopArea:1", "Gare - Rue Verte", 1, ["ASTUCE:Line:T1"]),
	stopArea("ASTUCE:StopArea:2", "Théâtre des Arts", 1, ["ASTUCE:Line:T1", "ASTUCE:Line:F1"]),
	stopArea("ASTUCE:StopArea:3", "Gare", 1),
	stopArea("TCL:StopArea:1", "Gare Part-Dieu", 2),
]);

describe("buildStopSearchIndex", () => {
	it("indexes stop areas by line", () => {
		expect(index.byLineRef.get("ASTUCE:Line:T1")?.map((stopArea) => stopArea.ref)).toEqual([
			"ASTUCE:StopArea:1",
			"ASTUCE:StopArea:2",
		]);
	});
});

describe("searchIndexedStopAreas", () => {
	const search = (query: string, networkIds?: number[]) =>
		searchIndexedStopAreas(index.stopAreas, { query, networkIds, limit: 10 }).map((stopArea) => stopArea.name);

	it("ranks exact matches, then prefixes (shortest names first), then substrings", () => {
		expect(search("gare")).toEqual(["Gare", "Gare Part-Dieu", "Gare - Rue Verte"]);
		expect(search("arts")).toEqual(["Théâtre des Arts"]);
	});

	it("ignores accents, case and punctuation", () => {
		expect(search("THEATRE des arts")).toEqual(["Théâtre des Arts"]);
		expect(search("gare rue-verte")).toEqual(["Gare - Rue Verte"]);
	});

	it("matches words given in any order by their prefix", () => {
		expect(search("part gare")).toEqual(["Gare Part-Dieu"]);
	});

	it("filters by network", () => {
		expect(search("gare", [2])).toEqual(["Gare Part-Dieu"]);
	});

	it("returns nothing for an empty query", () => {
		expect(search("  -  ")).toEqual([]);
	});
});
