import { describe, expect, it } from "vitest";

import { indexStopAreas } from "../import/import-gtfs.js";
import { Agency } from "../model/agency.js";
import { Route } from "../model/route.js";
import { Service } from "../model/service.js";
import { Source, type SourceOptions } from "../model/source.js";
import { Stop } from "../model/stop.js";
import { StopTimeStore } from "../model/stop-time-store.js";
import { Trip } from "../model/trip.js";

import { computeJourneyCalls } from "./serve-journey-calls.js";

const HOUR = 3600;

function makeSource(tripId: string, options?: Partial<SourceOptions>) {
	const agency = new Agency("agency", "Agency", "Europe/Paris");
	const route = new Route("line:1", agency, "1", "BUS");
	const weekdays = new Service("weekdays", [true, true, true, true, true, false, false]);
	const stops = [new Stop("A", "Alpha", 0, 0), new Stop("B", "Bravo", 0, 0.01), new Stop("C", "Charlie", 0, 0.02)];
	const store = StopTimeStore.fromStops(
		stops,
		new Uint8Array([1, 2, 3]),
		new Uint8Array([0, 0, 0]),
		new Uint32Array([8 * HOUR, 8 * HOUR + 600, 8 * HOUR + 1200]),
		new Uint32Array([8 * HOUR, 8 * HOUR + 600, 8 * HOUR + 1200]),
		new Float32Array([0, 1000, 2000]),
		new Uint32Array([0]),
		new Uint32Array([3]),
		new Uint32Array([8 * HOUR]),
		new Uint32Array([8 * HOUR + 1200]),
		new Uint32Array([8 * HOUR + 1200]),
	);
	const trip = new Trip(0, tripId, route, weekdays, store, 0, "Charlie");

	const source = new Source("test", {
		staticResourceHref: "https://example.com/gtfs.zip",
		getNetworkRef: () => "NET",
		...options,
	});
	source.gtfs = {
		routes: new Map([[route.id, route]]),
		stops: new Map(stops.map((stop) => [stop.id, stop])),
		trips: new Map([[trip.id, trip]]),
		...indexStopAreas(store, [trip]),
		shapes: new Map(),
		journeys: new Map(),
		stopTimeStore: store,
		importedAt: Temporal.Instant.from("2026-12-14T00:00:00Z"),
	};
	return source;
}

describe("computeJourneyCalls", () => {
	it("renvoie la desserte théorique complète de la course, du premier au dernier arrêt", () => {
		const source = makeSource("T1");

		expect(computeJourneyCalls([source], "NET:ServiceJourney:T1", "2026-12-14")).toEqual([
			{
				aimedTime: "2026-12-14T08:00:00+01:00",
				stopRef: "NET:StopPoint:A",
				stopName: "Alpha",
				stopOrder: 1,
				callStatus: "SCHEDULED",
			},
			{
				aimedTime: "2026-12-14T08:10:00+01:00",
				stopRef: "NET:StopPoint:B",
				stopName: "Bravo",
				stopOrder: 2,
				callStatus: "SCHEDULED",
			},
			{
				aimedTime: "2026-12-14T08:20:00+01:00",
				stopRef: "NET:StopPoint:C",
				stopName: "Charlie",
				stopOrder: 3,
				callStatus: "SCHEDULED",
			},
		]);
	});

	it("ignore une course qui ne circule pas à la date demandée", () => {
		expect(computeJourneyCalls([makeSource("T1")], "NET:ServiceJourney:T1", "2026-12-20")).toBeUndefined();
	});

	it("ignore une course d'un autre réseau", () => {
		expect(computeJourneyCalls([makeSource("T1")], "OTHER:ServiceJourney:T1", "2026-12-14")).toBeUndefined();
	});

	it("retrouve une course dont la référence est transformée par la configuration", () => {
		const source = makeSource("T1", { mapTripRef: (tripId) => `trip-${tripId}` });

		expect(computeJourneyCalls([source], "NET:ServiceJourney:T1", "2026-12-14")).toBeUndefined();
		expect(computeJourneyCalls([source], "NET:ServiceJourney:trip-T1", "2026-12-14")).toHaveLength(3);
	});

	it("retrouve une course dont l'identifiant contient le séparateur des références", () => {
		const source = makeSource("ligne:42");

		expect(computeJourneyCalls([source], "NET:ServiceJourney:lignex42", "2026-12-14")).toHaveLength(3);
	});
});
