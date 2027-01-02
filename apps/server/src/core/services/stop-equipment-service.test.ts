import { beforeEach, describe, expect, it, vi } from "vitest";

import { redis } from "../redis.js";
import { resolveStop } from "./stop-area-service.js";
import { findStopEquipments } from "./stop-equipment-service.js";

vi.mock("../redis.js", () => ({ redis: { get: vi.fn() } }));
vi.mock("./stop-area-service.js", () => ({ resolveStop: vi.fn() }));

const stopArea = { ref: "NET:StopArea:S" };
const equipments = [
	{ id: "station", type: "ELEVATOR", status: "IN_SERVICE" },
	{ id: "both", type: "ELEVATOR", status: "IN_SERVICE", stopPointRefs: ["NET:StopPoint:M0", "NET:StopPoint:M1"] },
	{ id: "one", type: "ESCALATOR", status: "OUT_OF_SERVICE", stopPointRefs: ["NET:StopPoint:M1"] },
];

const idsOf = async (ref: string) => (await findStopEquipments(ref))?.map(({ id }) => id);

describe("findStopEquipments", () => {
	beforeEach(() => {
		vi.mocked(redis.get).mockResolvedValue(JSON.stringify(equipments));
		vi.mocked(resolveStop).mockImplementation(
			async (ref) =>
				({
					stopArea,
					stopPointRef: ref === stopArea.ref ? undefined : ref,
					stopRefs: new Set([ref]),
				}) as unknown as Awaited<ReturnType<typeof resolveStop>>,
		);
	});

	it("lists every equipment of a station", async () => {
		expect(await idsOf(stopArea.ref)).toEqual(["station", "both", "one"]);
	});

	it("keeps only the equipments that serve the platform", async () => {
		expect(await idsOf("NET:StopPoint:M0")).toEqual(["station", "both"]);
		expect(await idsOf("NET:StopPoint:M1")).toEqual(["station", "both", "one"]);
		expect(await idsOf("NET:StopPoint:BUS")).toEqual(["station"]);
	});
});
