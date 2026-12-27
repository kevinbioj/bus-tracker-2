import { describe, expect, it, vi } from "vitest";

import type { StopArea } from "./stop-area-service.js";

vi.mock("../database/database.js", () => ({ database: {} }));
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

const networks = [
	{ id: 1, name: "Réseau Astuce", authority: "Rouen" },
	{ id: 2, name: "TCL", authority: "SYTRAL – Métropole de Lyon" },
	{ id: 3, name: "Rémi en Loiret", authority: null },
	{ id: 4, name: "MAT", authority: "Saint-Malo Agglomération" },
];

const index = buildStopSearchIndex(
	[
		stopArea("ASTUCE:StopArea:1", "Gare - Rue Verte", 1, ["ASTUCE:Line:T1"]),
		stopArea("ASTUCE:StopArea:2", "Théâtre des Arts", 1, ["ASTUCE:Line:T1", "ASTUCE:Line:F1"]),
		stopArea("ASTUCE:StopArea:3", "Gare", 1),
		stopArea("TCL:StopArea:1", "Gare Part-Dieu", 2, [], lyon),
	],
	networks,
);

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
		searchIndexedStopAreas(index, { query, networkIds, limit: 10 }).map((stopArea) => stopArea.name);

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
			searchIndexedStopAreas(index, { query: "gare", near, limit: 10 }).map((stopArea) => stopArea.name);
		expect(searchNear(lyon)).toEqual(["Gare Part-Dieu", "Gare", "Gare - Rue Verte"]);
		expect(searchNear(rouen)).toEqual(["Gare", "Gare - Rue Verte", "Gare Part-Dieu"]);
	});

	it("ranks equally relevant stop areas by distance", () => {
		const mairies = buildStopSearchIndex(
			[
				stopArea("ASTUCE:StopArea:1", "Mairie", 1, [], { latitude: 49.5, longitude: 1.09 }),
				stopArea("ASTUCE:StopArea:2", "Mairie", 1, [], { latitude: 49.45, longitude: 1.09 }),
			],
			networks,
		);
		const matches = searchIndexedStopAreas(mairies, { query: "mairie", near: rouen, limit: 10 });
		expect(matches.map((stopArea) => stopArea.ref)).toEqual(["ASTUCE:StopArea:2", "ASTUCE:StopArea:1"]);
	});

	it("finds the stop areas of a network named in the query, wherever its name stands", () => {
		expect(search("TCL gare")).toEqual(["Gare Part-Dieu"]);
		expect(search("gare astuce")).toEqual(["Gare", "Gare - Rue Verte"]);
		expect(search("réseau astuce theatre")).toEqual(["Théâtre des Arts"]);
		expect(search("tcl théâtre")).toEqual([]);
	});

	it("finds the stop areas of a network named by its authority", () => {
		expect(search("gare lyon")).toEqual(["Gare Part-Dieu"]);
		expect(search("Part-Dieu Métropole de Lyon")).toEqual(["Gare Part-Dieu"]);
		expect(search("rouen theatre")).toEqual(["Théâtre des Arts"]);
	});

	it("keeps the words of the stop name that the authority shares", () => {
		const stops = buildStopSearchIndex(
			[stopArea("TCL:StopArea:1", "Hôtel - Rue Neuve", 2), stopArea("TCL:StopArea:2", "Hôtel de Ville", 2)],
			networks,
		);
		const matches = searchIndexedStopAreas(stops, { query: "Hôtel de Ville Lyon", limit: 10 });
		expect(matches.map((stopArea) => stopArea.name)).toEqual(["Hôtel de Ville"]);
	});

	it("does not take a generic word for a network name, but drops it along with one", () => {
		const stops = buildStopSearchIndex([stopArea("MAT:StopArea:1", "Gare", 4)], networks);
		const searchMat = (query: string) => searchIndexedStopAreas(stops, { query, limit: 10 }).length;
		expect(searchMat("gare agglomération")).toBe(0);
		expect(searchMat("gare saint")).toBe(0);
		expect(searchMat("gare saint-malo")).toBe(1);
	});

	it("ranks a distant full match before surrounding stop areas of a named network", () => {
		const stops = buildStopSearchIndex(
			[
				stopArea("TCL:StopArea:1", "Gare Part-Dieu", 2, [], lyon),
				stopArea("ASTUCE:StopArea:1", "Gare de Lyon", 1, [], rouen),
			],
			networks,
		);
		const matches = searchIndexedStopAreas(stops, { query: "gare de lyon", near: lyon, limit: 10 });
		expect(matches.map((stopArea) => stopArea.name)).toEqual(["Gare de Lyon", "Gare Part-Dieu"]);
	});

	it("does not list a whole network when only its name is given", () => {
		expect(search("astuce")).toEqual([]);
		expect(search("lyon")).toEqual([]);
	});

	it("ranks names containing the whole query before those of a named network", () => {
		const homonyms = buildStopSearchIndex(
			[stopArea("TCL:StopArea:1", "Gare", 2), stopArea("ASTUCE:StopArea:1", "Dépôt TCL Gare", 1)],
			networks,
		);
		const matches = searchIndexedStopAreas(homonyms, { query: "tcl gare", limit: 10 });
		expect(matches.map((stopArea) => stopArea.name)).toEqual(["Dépôt TCL Gare", "Gare"]);
	});

	it("does not take a short word for a network name", () => {
		const { stopAreas, networkLabels } = buildStopSearchIndex([stopArea("REMI:StopArea:1", "Gare", 3)], networks);
		expect(searchIndexedStopAreas({ stopAreas, networkLabels }, { query: "gare en", limit: 10 })).toEqual([]);
	});

	it("returns nothing for an empty query", () => {
		expect(search("  -  ")).toEqual([]);
	});
});
