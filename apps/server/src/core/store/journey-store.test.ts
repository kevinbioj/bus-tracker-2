import { afterEach, describe, expect, it, vi } from "vitest";

import type { DisposeableVehicleJourney } from "../journey.js";
import {
	allJourneys,
	getJourney,
	isInView,
	journeyOfVehicle,
	journeysInView,
	journeysOfLine,
	onJourneysChanged,
	storeJourneys,
	withdrawJourneys,
} from "./journey-store.js";

function makeJourney(
	id: string,
	latitude: number,
	longitude: number,
	{
		lineId,
		networkId = 1,
		vehicleId,
		type = "COMPUTED",
		recordedAt = "2026-12-11T12:00:00+01:00",
	}: { lineId?: number; networkId?: number; vehicleId?: number; type?: string; recordedAt?: string } = {},
) {
	return {
		id,
		lineId,
		networkId,
		countryCode: "FR",
		vehicle: vehicleId !== undefined ? { id: vehicleId, number: String(vehicleId) } : undefined,
		position: { latitude, longitude, type, atStop: false, recordedAt },
		updatedAt: recordedAt,
	} as unknown as DisposeableVehicleJourney;
}

function createRandom(seed: number) {
	let state = seed;
	return () => {
		state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
		return state / 2 ** 32;
	};
}

const ids = (journeys: Iterable<DisposeableVehicleJourney>) => [...journeys].map(({ id }) => id).toSorted();

afterEach(() => {
	withdrawJourneys([...allJourneys()].map(({ id }) => id));
});

describe("journeysInView", () => {
	it("retrouve exactement les courses du périmètre, quel qu'il soit", () => {
		const random = createRandom(42);
		const journeys = Array.from({ length: 5_000 }, (_, index) =>
			makeJourney(`j${index}`, 41 + random() * 10, -5 + random() * 14, {
				lineId: Math.floor(random() * 50),
				networkId: Math.floor(random() * 10),
			}),
		);
		storeJourneys(journeys);

		for (let run = 0; run < 200; run++) {
			const swLat = 40 + random() * 12;
			const swLon = -6 + random() * 16;
			const view = {
				swLat,
				swLon,
				neLat: swLat + random() * (run % 10 === 0 ? 20 : 0.5),
				neLon: swLon + random() * (run % 10 === 0 ? 20 : 0.5),
				lineIds: run % 7 === 0 ? [Math.floor(random() * 50), Math.floor(random() * 50)] : undefined,
				networkIds: run % 11 === 0 ? [Math.floor(random() * 10)] : undefined,
			};

			expect(ids(journeysInView(view))).toEqual(ids(journeys.filter((journey) => isInView(journey, view))));
		}
	});

	it("suit une course qui se déplace ou change de ligne, et l'oublie quand elle disparaît", () => {
		const bounds = { swLat: 48.8, swLon: 2.3, neLat: 48.9, neLon: 2.4 };

		storeJourneys([makeJourney("moving", 48.85, 2.35, { lineId: 1 })]);
		expect(ids(journeysInView(bounds))).toEqual(["moving"]);

		storeJourneys([makeJourney("moving", 45.75, 4.85, { lineId: 2 })]);
		expect(ids(journeysInView(bounds))).toEqual([]);
		expect(ids(journeysOfLine(1))).toEqual([]);
		expect(ids(journeysInView({ ...bounds, lineIds: [2] }))).toEqual(["moving"]);

		withdrawJourneys(["moving"]);
		expect(ids(journeysOfLine(2))).toEqual([]);
		expect(ids(journeysInView({ swLat: -90, swLon: -180, neLat: 90, neLon: 180 }))).toEqual([]);
	});

	it("accepte des bornes au-delà du globe, comme celles d'une carte très dézoomée", () => {
		storeJourneys([makeJourney("edge", 89.99, 179.99), makeJourney("other-edge", -89.99, -179.99)]);

		expect(ids(journeysInView({ swLat: -100, swLon: -540, neLat: 100, neLon: 540 }))).toEqual(["edge", "other-edge"]);
	});

	it("ignore les bornes quand des lignes ou des réseaux sont demandés", () => {
		const bounds = { swLat: 48.8, swLon: 2.3, neLat: 48.9, neLon: 2.4 };
		storeJourneys([makeJourney("far", 45.75, 4.85, { lineId: 7, networkId: 3 })]);

		expect(ids(journeysInView(bounds))).toEqual([]);
		expect(ids(journeysInView({ ...bounds, lineIds: [7] }))).toEqual(["far"]);
		expect(ids(journeysInView({ ...bounds, networkIds: [3] }))).toEqual(["far"]);
		expect(ids(journeysInView({ ...bounds, lineIds: [8], networkIds: [3] }))).toEqual([]);
	});
});

describe("journeyOfVehicle", () => {
	it("rattache un véhicule publié sous deux clés à sa position la plus récente", () => {
		storeJourneys([
			makeJourney("old-key", 48.85, 2.35, { vehicleId: 12, recordedAt: "2026-12-11T12:00:00+01:00" }),
			makeJourney("new-key", 48.85, 2.35, { vehicleId: 12, recordedAt: "2026-12-11T12:01:00+01:00" }),
		]);

		expect(journeyOfVehicle(12)?.id).toBe("new-key");
		expect(journeyOfVehicle(13)).toBeUndefined();
	});
});

describe("withdrawJourneys", () => {
	it("retire les courses calculées et préserve celles suivies en GPS", () => {
		storeJourneys([makeJourney("computed", 0, 0), makeJourney("gps", 0, 0, { type: "GPS" })]);
		const listener = vi.fn();
		const unsubscribe = onJourneysChanged(listener);

		withdrawJourneys(["computed", "gps", "unknown"]);
		unsubscribe();

		expect(getJourney("computed")).toBeUndefined();
		expect(getJourney("gps")).toBeDefined();
		expect(listener).toHaveBeenCalledExactlyOnceWith(["computed"]);
	});
});
