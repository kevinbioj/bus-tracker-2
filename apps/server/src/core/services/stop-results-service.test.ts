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

const summarize = (networks: ReturnType<typeof groupLinesByNetwork>) =>
	networks.map(({ id, lines }) => [id, lines.map(({ number }) => number)]);

describe("groupLinesByNetwork", () => {
	it("puts the main network first and sorts lines as their network does", () => {
		const lines = [line(1, 1, "10"), line(2, 2, "K1"), line(3, 1, "9"), line(4, 1, "T4", 1)];
		expect(summarize(groupLinesByNetwork(2, [1, 2], lines))).toEqual([
			[2, ["K1"]],
			[1, ["T4", "9", "10"]],
		]);
	});

	it("leaves out networks without any line", () => {
		expect(summarize(groupLinesByNetwork(1, [1, 2], [line(1, 2, "K1")]))).toEqual([[2, ["K1"]]]);
	});

	it("keeps the main network when no line is known", () => {
		expect(summarize(groupLinesByNetwork(1, [1, 2], []))).toEqual([[1, []]]);
	});
});
