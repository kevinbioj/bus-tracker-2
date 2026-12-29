import { beforeEach, describe, expect, it, vi } from "vitest";

const stored = new Map<string, string>();

vi.mock("../redis.js", () => ({
	assertRedisConnected: vi.fn(),
	redis: {
		mget: vi.fn(async (...keys: string[]) => keys.map((key) => stored.get(key) ?? null)),
		get: vi.fn(async (key: string) => stored.get(key) ?? null),
		send: vi.fn(async () => 0),
	},
	subscribe: vi.fn(),
}));
vi.mock("./ref-service.js", () => ({
	resolveNetworkIds: vi.fn(async (refs: string[]) => new Map(refs.map((ref, index) => [ref, index + 1]))),
}));

const { stopAreaKey, stopPointAreaKey } = await import("@bus-tracker/contracts");
const { findStopCodes, resolveStop } = await import("./stop-area-service.js");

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

describe("resolveStop", () => {
	beforeEach(() => {
		stored.clear();
		stored.set(
			stopAreaKey("NOMAD-76:StopArea:S"),
			JSON.stringify({
				ref: "NOMAD-76:StopArea:S",
				networkRef: "NOMAD-76",
				networkRefs: ["NOMAD-76", "NOMAD-27"],
				stopRefs: [
					"NOMAD-76:StopPoint:1",
					"NOMAD-76:StopPoint:2",
					"NOMAD-27:StopPoint:1",
					"NOMAD-27:StopPoint:2",
					"NOMAD-27:StopPoint:3",
				],
				stopPoints: [{ ref: "NOMAD-76:StopPoint:1" }, { ref: "NOMAD-76:StopPoint:2" }],
			}),
		);
		for (const ref of ["NOMAD-27:StopPoint:2", "NOMAD-27:StopPoint:3"]) {
			stored.set(stopPointAreaKey(ref), "NOMAD-76:StopArea:S");
		}
	});

	it("recognizes a platform designated under a secondary network", async () => {
		const stop = await resolveStop("NOMAD-27:StopPoint:2");
		expect(stop?.stopPointRef).toBe("NOMAD-76:StopPoint:2");
		expect(stop?.stopPoint).toEqual({ ref: "NOMAD-76:StopPoint:2" });
		expect([...(stop?.stopRefs ?? [])].toSorted()).toEqual(["NOMAD-27:StopPoint:2", "NOMAD-76:StopPoint:2"]);
	});

	it("keeps the requested ref of a platform its station does not describe", async () => {
		const stop = await resolveStop("NOMAD-27:StopPoint:3");
		expect(stop?.stopPointRef).toBe("NOMAD-27:StopPoint:3");
		expect(stop?.stopPoint).toBeUndefined();
	});

	it("does not designate any platform for a station", async () => {
		const stop = await resolveStop("NOMAD-76:StopArea:S");
		expect(stop?.stopPointRef).toBeUndefined();
		expect(stop?.stopRefs.size).toBe(5);
	});
});
