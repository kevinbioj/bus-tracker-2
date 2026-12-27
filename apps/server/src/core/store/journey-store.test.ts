import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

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

describe("passedCalls", () => {
	const at = (time: string) => `2026-12-11T${time}:00+01:00`;
	const call = (stopOrder: number, expected?: string, callStatus = "SCHEDULED") => ({
		stopRef: `N:StopPoint:${stopOrder}`,
		stopName: `Arrêt ${stopOrder}`,
		stopOrder,
		aimedTime: at(`12:0${stopOrder}`),
		expectedTime: expected && at(expected),
		callStatus,
	});

	function publish(now: string, calls: ReturnType<typeof call>[] | undefined, extra: object = {}) {
		vi.setSystemTime(at(now));
		const journey = makeJourney("bus", 48.85, 2.35, { recordedAt: at(now) });
		storeJourneys([
			{ ...journey, journeyRef: "N:ServiceJourney:1", serviceDate: "2026-12-11", calls, ...extra } as never,
		]);
		return getJourney("bus")?.passedCalls?.map(({ stopOrder, expectedTime }) => [
			stopOrder,
			expectedTime?.slice(11, 16),
		]);
	}

	beforeEach(() => void vi.useFakeTimers({ toFake: ["Date"] }));
	afterEach(() => void vi.useRealTimers());

	it("garde la dernière heure annoncée de chaque arrêt desservi", () => {
		expect(publish("12:00", [call(1, "12:02"), call(2, "12:04"), call(3, "12:05")])).toBeUndefined();
		expect(publish("12:03", [call(2, "12:05"), call(3, "12:06")])).toEqual([[1, "12:02"]]);
		expect(publish("12:07", [call(3, "12:08")])).toEqual([
			[1, "12:02"],
			[2, "12:05"],
		]);
	});

	it("ramène au dernier relevé l'heure d'un arrêt quitté en avance", () => {
		publish("12:00", [call(1, "12:05"), call(2, "12:07")]);
		expect(publish("12:03", [call(2, "12:06")])).toEqual([[1, "12:03"]]);

		publish("12:00", [call(1, "12:05"), call(2, "12:07")]);
		const position = {
			latitude: 48.85,
			longitude: 2.35,
			type: "GPS",
			atStop: false,
			recordedAt: "2026-12-11T11:03:20.5Z",
		};
		expect(publish("12:04", [call(2, "12:06")], { position })).toEqual([[1, "12:03"]]);
	});

	it("rend à la desserte les arrêts qu'un véhicule n'avait finalement pas passés", () => {
		publish("12:00", [call(1, "12:01"), call(2, "12:02"), call(3, "12:03")]);
		publish("12:04", [call(3, "12:05")]);
		expect(publish("12:05", [call(2, "12:06"), call(3, "12:07")])).toEqual([[1, "12:01"]]);
	});

	it("laisse à l'horaire théorique ce qu'il suffit à dire, sauf pour une course ajoutée qu'il ignore", () => {
		const calls = [call(1), call(2, undefined, "SKIPPED"), call(3)];
		publish("12:00", calls);
		expect(publish("12:03", [call(3)])).toEqual([[2, undefined]]);

		publish("12:00", calls, { journeyRef: "N:ServiceJourney:2" });
		expect(publish("12:03", [call(3)], { journeyRef: "N:ServiceJourney:2", isAdded: true })).toEqual([
			[1, undefined],
			[2, undefined],
		]);
	});

	it("repart de zéro à la course suivante, mais survit à une publication sans desserte", () => {
		publish("12:00", [call(1, "12:01"), call(2, "12:02")]);
		publish("12:02", [call(2, "12:03")]);
		expect(publish("12:02", undefined)).toEqual([[1, "12:01"]]);
		expect(publish("12:04", [call(2, "12:05")], { journeyRef: "N:ServiceJourney:3" })).toBeUndefined();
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
