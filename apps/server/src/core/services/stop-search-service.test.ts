import { describe, expect, it, vi } from "vitest";

import type { StopArea } from "./stop-area-service.js";

vi.mock("../redis.js", () => ({ redis: { connected: false } }));
vi.mock("./stop-area-service.js", () => ({ onStopAreasInvalidated: vi.fn() }));

const { buildStopSearchIndex, searchIndexedStopAreas } = await import("./stop-search-service.js");

const rouen = { latitude: 49.44, longitude: 1.09 };
const lyon = { latitude: 45.76, longitude: 4.86 };

const stopArea = (
	ref: string,
	name: string,
	networkId: number,
	lineRefs: string[] = [],
	position = rouen,
): StopArea => ({
	ref,
	name,
	...position,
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
	stopArea("TCL:StopArea:1", "Gare Part-Dieu", 2, [], lyon),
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

	it("ranks surrounding stop areas first, whatever their score", () => {
		const searchNear = (near: typeof rouen) =>
			searchIndexedStopAreas(index.stopAreas, { query: "gare", near, limit: 10 }).map((stopArea) => stopArea.name);
		expect(searchNear(lyon)).toEqual(["Gare Part-Dieu", "Gare", "Gare - Rue Verte"]);
		expect(searchNear(rouen)).toEqual(["Gare", "Gare - Rue Verte", "Gare Part-Dieu"]);
	});

	it("ranks equally relevant stop areas by distance", () => {
		const { stopAreas } = buildStopSearchIndex([
			stopArea("ASTUCE:StopArea:1", "Mairie", 1, [], { latitude: 49.5, longitude: 1.09 }),
			stopArea("ASTUCE:StopArea:2", "Mairie", 1, [], { latitude: 49.45, longitude: 1.09 }),
		]);
		const matches = searchIndexedStopAreas(stopAreas, { query: "mairie", near: rouen, limit: 10 });
		expect(matches.map((stopArea) => stopArea.ref)).toEqual(["ASTUCE:StopArea:2", "ASTUCE:StopArea:1"]);
	});

	it("returns nothing for an empty query", () => {
		expect(search("  -  ")).toEqual([]);
	});
});
