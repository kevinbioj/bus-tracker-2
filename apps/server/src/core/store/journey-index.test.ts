import { describe, expect, it } from "vitest";

import type { DisposeableVehicleJourney } from "../../types/disposeable-vehicle-journey.js";
import { type MarkersFilter, matchesMarkersFilter } from "../services/vehicle-journey-markers.js";
import { findCandidateJourneyIds, indexJourney, unindexJourney } from "./journey-index.js";

function makeJourney(
	id: string,
	latitude: number,
	longitude: number,
	{ lineId, networkId = 1 }: { lineId?: number; networkId?: number } = {},
) {
	return {
		id,
		lineId,
		networkId,
		countryCode: "FR",
		position: { latitude, longitude, type: "GPS", atStop: false, recordedAt: "2026-12-11T12:00:00+01:00" },
	} as unknown as DisposeableVehicleJourney;
}

function createRandom(seed: number) {
	let state = seed;
	return () => {
		state = (Math.imul(state, 1664525) + 1013904223) >>> 0;
		return state / 2 ** 32;
	};
}

describe("findCandidateJourneyIds", () => {
	it("retrouve tous les trajets que le filtre retient, sans parcourir les cases hors champ", () => {
		const random = createRandom(42);
		const journeys = Array.from({ length: 5_000 }, (_, index) =>
			makeJourney(`j${index}`, 41 + random() * 10, -5 + random() * 14, {
				lineId: Math.floor(random() * 50),
				networkId: Math.floor(random() * 10),
			}),
		);
		for (const journey of journeys) indexJourney(journey);

		for (let run = 0; run < 200; run++) {
			const swLat = 40 + random() * 12;
			const swLon = -6 + random() * 16;
			const filter: MarkersFilter = {
				swLat,
				swLon,
				neLat: swLat + random() * (run % 10 === 0 ? 20 : 0.5),
				neLon: swLon + random() * (run % 10 === 0 ? 20 : 0.5),
				lineIds: run % 7 === 0 ? [Math.floor(random() * 50), Math.floor(random() * 50)] : undefined,
				networkIds: run % 11 === 0 ? [Math.floor(random() * 10)] : undefined,
			};

			const expected = journeys.filter((journey) => matchesMarkersFilter(journey, filter)).map(({ id }) => id);
			const candidates = new Set(findCandidateJourneyIds(filter));

			for (const id of expected) expect(candidates.has(id)).toBe(true);
			if (filter.lineIds === undefined && filter.networkIds === undefined && run % 10 !== 0) {
				expect(candidates.size).toBeLessThan(journeys.length / 10);
			}
		}

		for (const journey of journeys) unindexJourney(journey.id);
	});

	it("suit un trajet qui se déplace ou change de ligne, et l'oublie quand il disparaît", () => {
		const bounds = { swLat: 48.8, swLon: 2.3, neLat: 48.9, neLon: 2.4 };
		let current = makeJourney("moving", 48.85, 2.35, { lineId: 1 });
		const visible = (filter: MarkersFilter) =>
			[...findCandidateJourneyIds(filter)].filter((id) => id === current.id && matchesMarkersFilter(current, filter));

		indexJourney(current);
		expect(visible(bounds)).toEqual(["moving"]);

		current = makeJourney("moving", 45.75, 4.85, { lineId: 2 });
		indexJourney(current);
		expect(visible(bounds)).toEqual([]);
		expect(visible({ ...bounds, lineIds: [1] })).toEqual([]);
		expect(visible({ ...bounds, lineIds: [2] })).toEqual(["moving"]);

		unindexJourney("moving");
		expect([...findCandidateJourneyIds({ ...bounds, lineIds: [2] })]).toEqual([]);
		expect([...findCandidateJourneyIds({ swLat: -90, swLon: -180, neLat: 90, neLon: 180 })]).toEqual([]);
	});

	it("accepte des bornes au-delà du globe, comme celles d'une carte très dézoomée", () => {
		indexJourney(makeJourney("edge", 89.99, 179.99));
		indexJourney(makeJourney("other-edge", -89.99, -179.99));

		const ids = [...findCandidateJourneyIds({ swLat: -100, swLon: -540, neLat: 100, neLon: 540 })];
		expect(ids.toSorted()).toEqual(["edge", "other-edge"]);

		unindexJourney("edge");
		unindexJourney("other-edge");
	});
});

describe("matchesMarkersFilter", () => {
	const bounds = { swLat: 48.8, swLon: 2.3, neLat: 48.9, neLon: 2.4 };

	it("ignore les bornes quand des lignes ou des réseaux sont demandés", () => {
		const farAway = makeJourney("far", 45.75, 4.85, { lineId: 7, networkId: 3 });

		expect(matchesMarkersFilter(farAway, bounds)).toBe(false);
		expect(matchesMarkersFilter(farAway, { ...bounds, lineIds: [7] })).toBe(true);
		expect(matchesMarkersFilter(farAway, { ...bounds, networkIds: [3] })).toBe(true);
		expect(matchesMarkersFilter(farAway, { ...bounds, lineIds: [8], networkIds: [3] })).toBe(false);
	});

	it("filtre sur le pays et le type de position", () => {
		const journey = makeJourney("j", 48.85, 2.35);

		expect(matchesMarkersFilter(journey, { ...bounds, countryCodes: new Set(["BE"]) })).toBe(false);
		expect(matchesMarkersFilter(journey, { ...bounds, positionTypes: ["GPS"] })).toBe(true);
		expect(matchesMarkersFilter(journey, { ...bounds, positionTypes: ["SCHEDULED"] })).toBe(false);
		expect(matchesMarkersFilter(journey, { ...bounds, excludeScheduled: true })).toBe(true);
	});
});
