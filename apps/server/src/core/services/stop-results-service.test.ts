import type { StopPoint } from "@bus-tracker/contracts";
import { describe, expect, it, vi } from "vitest";

import type { StopArea } from "./stop-area-service.js";
import type { StopLine } from "./stop-results-service.js";

const knownLines: StopLine[] = [];

vi.mock("../database/database.js", () => ({
	database: { select: () => ({ from: () => ({ where: async () => knownLines }) }) },
}));
vi.mock("../redis.js", () => ({ redis: { connected: false } }));
vi.mock("./ref-service.js", () => ({ resolveLineRefs: vi.fn() }));
vi.mock("./stop-area-service.js", () => ({ findStopAreas: vi.fn(async () => []), resolveStop: vi.fn() }));
vi.mock("./stop-search-service.js", () => ({ searchStopAreas: vi.fn() }));

const { resolveLineRefs } = await import("./ref-service.js");
const { findStopAreas, resolveStop } = await import("./stop-area-service.js");
const { describePlatforms, describeStops, groupLinesByNetwork } = await import("./stop-results-service.js");

const line = (id: number, networkId: number, number: string, sortOrder: number | null = null): StopLine => ({
	id,
	networkId,
	number,
	sortOrder,
	girouetteNumber: null,
	cartridgeHref: null,
	color: null,
	textColor: null,
	type: "BUS",
});

const stopArea = (networkId: number, networkIds: number[], providerId = "rouen") => ({
	providerId,
	networkId,
	networkIds,
});

const summarize = (networks: ReturnType<typeof groupLinesByNetwork>) =>
	networks.map(({ id, lines }) => [id, lines.map(({ number }) => number)]);

describe("groupLinesByNetwork", () => {
	it("puts the main network first and sorts lines as their network does", () => {
		const lines = [line(1, 1, "10"), line(2, 2, "K1"), line(3, 1, "9"), line(4, 1, "T4", 1)];
		expect(summarize(groupLinesByNetwork(stopArea(2, [1, 2]), lines))).toEqual([
			[2, ["K1"]],
			[1, ["T4", "9", "10"]],
		]);
	});

	it("sorts networks sharing the same line order by their first line", () => {
		// Gare Saint-Lazare : métro, La Défense – Saint-Cloud, Transilien, Rive Droite, Vexin.
		const lines = [
			line(1, 1, "3", 3030),
			line(2, 2, "22", 100220),
			line(3, 3, "J", 2100),
			line(4, 4, "N01", 300010),
			line(5, 4, "20", 100200),
			line(6, 5, "N150", 301500),
			line(7, 6, "Nouvelle"),
		];
		expect(summarize(groupLinesByNetwork(stopArea(1, [6, 5, 1, 2, 3, 4], "idf"), lines))).toEqual([
			[3, ["J"]],
			[1, ["3"]],
			[4, ["20", "N01"]],
			[2, ["22"]],
			[5, ["N150"]],
			[6, ["Nouvelle"]],
		]);
	});

	it("leaves out networks without any line", () => {
		expect(summarize(groupLinesByNetwork(stopArea(1, [1, 2]), [line(1, 2, "K1")]))).toEqual([[2, ["K1"]]]);
	});

	it("keeps the main network when no line is known", () => {
		expect(summarize(groupLinesByNetwork(stopArea(1, [1, 2]), []))).toEqual([[1, []]]);
	});
});

describe("platforms", () => {
	const stopPoint = (id: string, overrides: Partial<StopPoint> = {}): StopPoint => ({
		ref: `NET:StopPoint:${id}`,
		latitude: 1,
		longitude: 2,
		lineRefs: ["NET:Line:15", "NET:Line:F2"],
		...overrides,
	});
	const verdrel: StopArea = {
		ref: "NET:StopArea:S",
		name: "Square Verdrel",
		latitude: 0,
		longitude: 0,
		networkRef: "NET",
		networkId: 1,
		networkIds: [1],
		mode: "BUS",
		providerId: "rouen",
		sourceId: "astuce",
		stopRefs: [],
		lineRefs: ["NET:Line:15", "NET:Line:F2", "NET:Line:F2bis"],
		updatedAt: "2026-12-29T17:00:00Z",
		stopPoints: [
			stopPoint("temporary", {
				temporary: true,
				lineDestinations: [{ lineRef: "NET:Line:15", direction: "OUTBOUND", destinations: ["Grand Val"] }],
			}),
			stopPoint("15", {
				lineDestinations: [{ lineRef: "NET:Line:15", direction: "OUTBOUND", destinations: ["Grand Val"] }],
			}),
			stopPoint("F2-back", {
				lineDestinations: [{ lineRef: "NET:Line:F2", direction: "INBOUND", destinations: ["La Vatine"] }],
			}),
			stopPoint("F2", {
				platformCode: "A",
				lineDestinations: [
					{ lineRef: "NET:Line:15", direction: "INBOUND", destinations: ["Jules Verne"] },
					{ lineRef: "NET:Line:15", direction: "OUTBOUND", destinations: ["Grand Val"] },
					{ lineRef: "NET:Line:F2", direction: "OUTBOUND", destinations: ["Tamarelle", "Gare"] },
					{ lineRef: "NET:Line:F2bis", direction: "OUTBOUND", destinations: ["Tamarelle"] },
				],
			}),
			stopPoint("arrivals", { lineDestinations: [] }),
		],
	};

	function serve(stopArea: StopArea) {
		knownLines.splice(0, Number.POSITIVE_INFINITY, line(1, 1, "15", 2), line(2, 1, "F2", 1));
		const ids = new Map([
			["NET:Line:15", 1],
			["NET:Line:F2", 2],
			["NET:Line:F2bis", 2],
		]);
		vi.mocked(resolveLineRefs).mockImplementation(
			async (refs) => new Map([...refs].map((ref) => [ref, { id: ids.get(ref)!, networkId: 1 }])),
		);
		vi.mocked(findStopAreas).mockImplementation(async (refs) => (refs.includes(stopArea.ref) ? [stopArea] : []));
		vi.mocked(resolveStop).mockImplementation(async (ref) => {
			const found = stopArea.stopPoints?.find((point) => ref.endsWith(point.ref.slice("NET".length)));
			return { stopArea, stopPoint: found, stopPointRef: found?.ref ?? ref, stopRefs: new Set([ref]) };
		});
	}

	const announced = (stops: Awaited<ReturnType<typeof describeStops>> | undefined) =>
		stops?.map(({ ref, networks }) => [
			ref,
			...networks.flatMap(({ lines }) =>
				lines.map(({ number, directions }) => [number, directions?.map(({ destinations }) => destinations)]),
			),
		]);

	it("lists the platforms one can board from, in the order of their lines, then of their directions", async () => {
		serve(verdrel);
		expect(announced(await describePlatforms(verdrel.ref))).toEqual([
			["NET:StopPoint:F2", ["F2", [["Tamarelle", "Gare"]]], ["15", [["Grand Val"], ["Jules Verne"]]]],
			["NET:StopPoint:F2-back", ["F2", [["La Vatine"]]]],
			["NET:StopPoint:15", ["15", [["Grand Val"]]]],
			["NET:StopPoint:temporary", ["15", [["Grand Val"]]]],
		]);
	});

	it("falls back to the lines alone when the provider does not publish destinations yet", async () => {
		serve({ ...verdrel, stopPoints: [stopPoint("15"), stopPoint("F2", { lineRefs: undefined })] });
		expect(announced(await describePlatforms(verdrel.ref))).toEqual([
			["NET:StopPoint:15", ["F2", undefined], ["15", undefined]],
			["NET:StopPoint:F2", ["F2", undefined], ["15", undefined]],
		]);
	});

	it("describes favorite stations and platforms, each under the requested ref", async () => {
		serve(verdrel);
		const [station, platform, ...others] = await describeStops([
			"OTHER:StopPoint:F2",
			verdrel.ref,
			"NET:StopPoint:gone",
		]);
		expect(station).toMatchObject({ ref: verdrel.ref, stationRef: undefined });
		expect(platform).toMatchObject({
			ref: "OTHER:StopPoint:F2",
			stationRef: verdrel.ref,
			name: "Square Verdrel",
			platformCode: "A",
			latitude: 1,
		});
		expect(others).toEqual([]);
	});
});
