import { describe, expect, it, vi } from "vitest";

import type { DisposeableVehicleJourney } from "../journey.js";
import { isMarkerVisible } from "./vehicle-journey-markers.js";

vi.mock("../database/database.js", () => ({ database: {} }));

const journey = {
	id: "j",
	networkId: 1,
	countryCode: "FR",
	position: { latitude: 48.85, longitude: 2.35, type: "GPS", atStop: false, recordedAt: "2026-12-11T12:00:00+01:00" },
} as unknown as DisposeableVehicleJourney;

const bounds = { swLat: 48.8, swLon: 2.3, neLat: 48.9, neLon: 2.4 };

describe("isMarkerVisible", () => {
	it("filtre sur le pays et le type de position", () => {
		expect(isMarkerVisible(journey, { ...bounds, countryCodes: ["BE"] })).toBe(false);
		expect(isMarkerVisible(journey, { ...bounds, countryCodes: [] })).toBe(true);
		expect(isMarkerVisible(journey, { ...bounds, positionTypes: ["GPS"] })).toBe(true);
		expect(isMarkerVisible(journey, { ...bounds, positionTypes: ["SCHEDULED"] })).toBe(false);
		expect(isMarkerVisible(journey, { ...bounds, excludeScheduled: true })).toBe(true);
	});

	it("montre la course sélectionnée hors du périmètre", () => {
		const elsewhere = { swLat: 0, swLon: 0, neLat: 1, neLon: 1 };
		expect(isMarkerVisible(journey, elsewhere)).toBe(false);
		expect(isMarkerVisible(journey, { ...elsewhere, includeMarker: "j" })).toBe(true);
	});
});
