import { encodeLinePath, toLinePathRef } from "@bus-tracker/contracts";
import { beforeEach, describe, expect, it, vi } from "vitest";

const { stored, lines } = vi.hoisted(() => ({
	stored: new Map<string, string>(),
	lines: [] as { references: string[] | null }[],
}));

vi.mock("../redis.js", () => ({
	assertRedisConnected: vi.fn(),
	redis: { mget: vi.fn(async (...keys: string[]) => keys.map((key) => stored.get(key) ?? null)) },
}));
vi.mock("../database/database.js", () => ({
	database: { select: () => ({ from: () => ({ where: async () => lines }) }) },
}));
vi.mock("./line-activity-service.js", () => ({ findActiveMonths: vi.fn(), findLatestServiceDate: vi.fn() }));

const { findPathBounds } = await import("./line-details-service.js");

const store = (ref: string, segments: [number, number][][]) =>
	stored.set(toLinePathRef(ref), JSON.stringify(encodeLinePath({ segments })));

describe("findPathBounds", () => {
	beforeEach(() => {
		stored.clear();
		lines.length = 0;
	});

	it("covers every known path, beyond a single read", async () => {
		lines.push({ references: null }, { references: ["NET:Line:unknown"] });
		for (let index = 0; index < 60; index += 1) {
			lines.push({ references: [`NET:Line:${index}`] });
			store(`NET:Line:${index}`, [
				[
					[49, 1],
					[49 + index / 100, 1 - index / 100],
				],
			]);
		}
		expect(await findPathBounds(1)).toEqual({ swLat: 49, swLon: 0.41, neLat: 49.59, neLon: 1 });
	});

	it("is unknown without any path", async () => {
		lines.push({ references: ["NET:Line:1"] });
		expect(await findPathBounds(2, [1])).toBeUndefined();
	});
});
