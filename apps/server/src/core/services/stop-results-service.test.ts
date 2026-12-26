import { describe, expect, it, vi } from "vitest";

import type { StopLine } from "./stop-results-service.js";

vi.mock("../database/database.js", () => ({ database: {} }));
vi.mock("../redis.js", () => ({ redis: { connected: false } }));
vi.mock("./ref-service.js", () => ({ resolveLineRefs: vi.fn() }));
vi.mock("./stop-area-service.js", () => ({ findStopAreas: vi.fn() }));
vi.mock("./stop-search-service.js", () => ({ searchStopAreas: vi.fn() }));

const { groupLinesByNetwork } = await import("./stop-results-service.js");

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
