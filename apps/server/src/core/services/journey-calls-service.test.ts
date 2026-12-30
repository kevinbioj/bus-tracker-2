import { beforeEach, describe, expect, it, vi } from "vitest";

const { requestReply } = vi.hoisted(() => ({ requestReply: vi.fn() }));
vi.mock("../redis-rpc.js", () => ({ createRedisRpc: () => requestReply }));

import { findScheduledJourney } from "./journey-calls-service.js";

const calls = [
	{
		aimedTime: "2026-12-25T10:00:00+01:00",
		stopRef: "NET:StopPoint:A",
		stopName: "A",
		stopOrder: 0,
		callStatus: "SCHEDULED",
	},
];

const fares = {
	zones: [],
	calls: [],
	fares: [{ name: "1 Voyage", amount: 1.8, currency: "EUR", media: [{ type: "BANK_CARD", amount: 1.8 }] }],
};

// Le cache survit d'un test à l'autre : chacun a sa course.
let count = 0;
const nextJourney = () => ({ journeyRef: `NET:ServiceJourney:${count++}`, serviceDate: "2026-12-25" });

describe("findScheduledJourney", () => {
	beforeEach(() => requestReply.mockReset());

	it("asks the provider once for concurrent and repeated requests", async () => {
		const journey = nextJourney();
		requestReply.mockResolvedValue({ requestId: "1", journeys: [{ ...journey, calls, fares }] });

		const results = await Promise.all([findScheduledJourney("hdf", journey), findScheduledJourney("hdf", journey)]);
		expect(results).toEqual([
			{ calls, fares },
			{ calls, fares },
		]);
		expect(await findScheduledJourney("hdf", journey)).toEqual({ calls, fares });

		expect(requestReply).toHaveBeenCalledOnce();
		expect(requestReply).toHaveBeenCalledWith("journey-calls:request:hdf", { journeys: [journey], fares: true }, 3_000);
	});

	it("remembers that the provider does not know the journey", async () => {
		const journey = nextJourney();
		requestReply.mockResolvedValue({ requestId: "1", journeys: [journey] });

		expect(await findScheduledJourney("hdf", journey)).toBeNull();
		expect(await findScheduledJourney("hdf", journey)).toBeNull();
		expect(requestReply).toHaveBeenCalledOnce();
	});

	it("fails without caching when the provider does not answer", async () => {
		const journey = nextJourney();
		requestReply.mockResolvedValueOnce(undefined);
		await expect(findScheduledJourney("hdf", journey)).rejects.toMatchObject({ status: 503 });

		requestReply.mockResolvedValueOnce({ requestId: "1", journeys: [{ ...journey, calls }] });
		expect(await findScheduledJourney("hdf", journey)).toEqual({ calls });
	});
});
