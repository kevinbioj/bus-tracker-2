import { describe, expect, it } from "vitest";

import { fromServiceMinute, toServiceMinute } from "./service-minutes.js";

describe("service minutes", () => {
	it("compte les minutes depuis minuit UTC du jour de service, dans les deux sens", () => {
		expect(toServiceMinute("2026-12-19", "2026-12-19T10:05:00+01:00")).toBe(545);
		expect(toServiceMinute("2026-12-19", "2026-12-19T00:30:00+01:00")).toBe(-30);
		expect(toServiceMinute("2026-12-19", "2026-12-20T01:10:00+01:00")).toBe(1450);
		expect(fromServiceMinute("2026-12-19", 545).toString()).toBe("2026-12-19T09:05:00Z");
	});
});
