import { beforeEach, describe, expect, it, vi } from "vitest";

const stored = new Map<string, string>();

vi.mock("../redis.js", () => ({
	assertRedisConnected: vi.fn(),
	redis: {
		mget: vi.fn(async (...keys: string[]) => keys.map((key) => stored.get(key) ?? null)),
		send: vi.fn(async () => 0),
	},
	subscribe: vi.fn(),
}));
vi.mock("./ref-service.js", () => ({ resolveNetworkIds: vi.fn() }));

const { stopAreaKey, stopPointAreaKey } = await import("@bus-tracker/contracts");
const { findStopCodes } = await import("./stop-area-service.js");

describe("findStopCodes", () => {
	beforeEach(() => {
		stored.clear();
		stored.set(
			stopAreaKey("MAIN:StopArea:1"),
			JSON.stringify({
				ref: "MAIN:StopArea:1",
				stopPoints: [
					{ ref: "MAIN:StopPoint:A", code: "10009" },
					{ ref: "MAIN:StopPoint:B", code: "10010" },
					{ ref: "MAIN:StopPoint:C" },
				],
			}),
		);
		for (const ref of ["MAIN:StopPoint:A", "OTHER:StopPoint:B", "MAIN:StopPoint:C"]) {
			stored.set(stopPointAreaKey(ref), "MAIN:StopArea:1");
		}
	});

	it("finds a platform under any network serving its station", async () => {
		const codes = await findStopCodes(["MAIN:StopPoint:A", "OTHER:StopPoint:B", "MAIN:StopPoint:A"]);
		expect([...codes]).toEqual([
			["MAIN:StopPoint:A", "10009"],
			["OTHER:StopPoint:B", "10010"],
		]);
	});

	it("leaves out platforms without a code and unknown ones", async () => {
		expect((await findStopCodes(["MAIN:StopPoint:C", "MAIN:StopPoint:Z"])).size).toBe(0);
	});
});
