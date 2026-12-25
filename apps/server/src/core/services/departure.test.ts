import { describe, expect, it } from "vitest";

import { type ResolvedDeparture, toPublicDeparture } from "./departure.js";

const departure: ResolvedDeparture = {
	stopRef: "NET:StopPoint:A",
	stopName: "A",
	lineRef: "NET:Line:1",
	lineId: 1,
	aimedTime: "2026-12-25T10:00:00+01:00",
	callStatus: "SCHEDULED",
	journeyRef: "NET:ServiceJourney:1",
	serviceDate: "2026-12-25",
	tracked: false,
	atStop: false,
	vehicleId: 5,
};

describe("toPublicDeparture", () => {
	it("exposes the journey reference of an untracked departure", () => {
		expect(toPublicDeparture(departure)).toMatchObject({
			journeyRef: "NET:ServiceJourney:1",
			serviceDate: "2026-12-25",
		});
	});

	it("keeps internal references out of a tracked departure", () => {
		const result = toPublicDeparture({ ...departure, tracked: true, journeyId: "NET::ServiceJourney:1:2026-12-25" });
		for (const key of ["journeyRef", "serviceDate", "lineRef", "vehicleId"]) expect(result).not.toHaveProperty(key);
	});
});
