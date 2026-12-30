import type { StopDeparture } from "@bus-tracker/contracts";
import { beforeEach, describe, expect, it, vi } from "vitest";

import type { DisposeableVehicleJourney } from "../journey.js";
import { resolveStop, type StopArea } from "./stop-area-service.js";
import { buildStopDepartures } from "./stop-board-service.js";
import { requestStopDepartures } from "./stop-departures-service.js";

const { journeys, invalidationListeners, stopArea } = vi.hoisted(() => ({
	journeys: new Map<string, DisposeableVehicleJourney>(),
	invalidationListeners: [] as ((source: undefined) => void)[],
	stopArea: {
		ref: "NET:StopArea:S",
		name: "Station",
		latitude: 0,
		longitude: 0,
		networkRef: "NET",
		stopRefs: ["NET:StopPoint:S1"],
		providerId: "provider",
		sourceId: "source",
		lineRefs: ["NET:Line:1"],
		updatedAt: "2026-11-25T09:00:00Z",
		mode: "BUS",
		networkId: 1,
		networkIds: [1],
	} satisfies StopArea,
}));

vi.mock("../store/journey-store.js", () => ({
	journeysOfNetwork: (networkId: number) => [...journeys.values()].filter((journey) => journey.networkId === networkId),
}));
vi.mock("./ref-service.js", () => ({
	findLinesRefs: vi.fn(),
	resolveLineRefs: vi.fn(async (refs: string[]) => new Map(refs.map((ref) => [ref, { id: 10, networkId: 1 }]))),
}));
vi.mock("./service-alert-service.js", () => ({ findStopAlerts: vi.fn() }));
vi.mock("./stop-area-service.js", () => ({
	resolveStop: vi.fn(async () => ({ stopArea, stopPointRef: undefined, stopRefs: new Set(stopArea.stopRefs) })),
	onStopAreasInvalidated: (listener: (source: undefined) => void) => invalidationListeners.push(listener),
}));
vi.mock("./stop-departures-service.js", () => ({ requestStopDepartures: vi.fn() }));

const inMinutes = (minutes: number) => new Date(Date.now() + minutes * 60_000).toISOString();

const providerDeparture = (overrides: Partial<StopDeparture> = {}): StopDeparture => ({
	stopRef: "NET:StopPoint:S1",
	stopName: "S1",
	lineRef: "NET:Line:1",
	aimedTime: inMinutes(5),
	callStatus: "SCHEDULED",
	journeyRef: "NET:ServiceJourney:T1",
	serviceDate: "2026-11-25",
	...overrides,
});

const trackedJourney = (type: "GPS" | "COMPUTED"): DisposeableVehicleJourney => ({
	id: "NET::VehicleTracking:42",
	countryCode: "FR",
	networkId: 1,
	lineId: 10,
	journeyRef: "NET:ServiceJourney:T1",
	serviceDate: "2026-11-25",
	position: { latitude: 0, longitude: 0, atStop: false, type, recordedAt: new Date().toISOString() },
	calls: [
		{
			aimedTime: inMinutes(5),
			expectedTime: inMinutes(6),
			stopRef: "NET:StopPoint:S1",
			stopName: "S1",
			stopOrder: 1,
			callStatus: "SCHEDULED",
		},
		{ aimedTime: inMinutes(15), stopRef: "NET:StopPoint:T", stopName: "T", stopOrder: 2, callStatus: "SCHEDULED" },
	],
	updatedAt: new Date().toISOString(),
});

async function departuresWith(departure: StopDeparture, journey: DisposeableVehicleJourney) {
	journeys.set(journey.id, journey);
	vi.mocked(requestStopDepartures).mockResolvedValue({
		departures: [departure],
		excludedJourneys: [],
		passedCallDetection: "VEHICLE",
	});
	const { payload } = await buildStopDepartures(stopArea.ref, "departures");
	if (payload === undefined) throw new Error("No departures payload");
	return payload.departures;
}

describe("buildStopDepartures", () => {
	beforeEach(() => {
		journeys.clear();
		for (const listener of invalidationListeners) listener(undefined);
	});

	it("rattache le passage à la course suivie", async () => {
		const [departure, ...others] = await departuresWith(providerDeparture(), trackedJourney("GPS"));

		expect(others).toEqual([]);
		expect(departure).toMatchObject({
			tracked: true,
			journeyId: "NET::VehicleTracking:42",
			callStatus: "SCHEDULED",
		});
	});

	it("garde l'acceptation des vélos du provider quand la course suivie l'ignore", async () => {
		const [departure] = await departuresWith(providerDeparture({ bikesAllowed: true }), trackedJourney("GPS"));

		expect(departure?.bikesAllowed).toBe(true);
	});

	it("préfère l'acceptation des vélos de la course suivie", async () => {
		const [departure] = await departuresWith(providerDeparture({ bikesAllowed: true }), {
			...trackedJourney("GPS"),
			bikesAllowed: false,
		});

		expect(departure?.bikesAllowed).toBe(false);
	});

	it("ne transporte ni les lignes ni les destinations des quais", async () => {
		vi.mocked(resolveStop).mockResolvedValueOnce({
			stopArea: {
				...stopArea,
				stopPoints: [
					{
						ref: "NET:StopPoint:S1",
						latitude: 0,
						longitude: 0,
						lineRefs: ["NET:Line:1"],
						lineDestinations: [{ lineRef: "NET:Line:1", destinations: ["T"] }],
					},
				],
			},
			stopPoint: undefined,
			stopPointRef: undefined,
			stopRefs: new Set(stopArea.stopRefs),
		});
		vi.mocked(requestStopDepartures).mockResolvedValue({
			departures: [],
			excludedJourneys: [],
			passedCallDetection: "SCHEDULE",
		});
		const { payload } = await buildStopDepartures(stopArea.ref, "departures");
		expect(payload?.stop.stopPoints).toEqual([{ ref: "NET:StopPoint:S1", latitude: 0, longitude: 0 }]);
	});

	it("donne le sens du passage, que le provider l'annonce ou non", async () => {
		const [scheduled] = await departuresWith(
			providerDeparture({ journeyRef: "NET:ServiceJourney:T2", direction: "INBOUND" }),
			{ ...trackedJourney("GPS"), calls: [] },
		);
		expect(scheduled).toMatchObject({ tracked: false, direction: "INBOUND" });

		for (const listener of invalidationListeners) listener(undefined);
		const [tracked] = await departuresWith(providerDeparture(), { ...trackedJourney("GPS"), direction: "OUTBOUND" });
		expect(tracked).toMatchObject({ tracked: true, direction: "OUTBOUND" });
	});

	it.each(["GPS", "COMPUTED"] as const)("annonce supprimée la course que suit encore un véhicule %s", async (type) => {
		const departures = await departuresWith(
			providerDeparture({ callStatus: "SKIPPED", canceled: true }),
			trackedJourney(type),
		);

		expect(departures).toHaveLength(1);
		expect(departures[0]).toMatchObject({ tracked: false, callStatus: "SKIPPED", canceled: true });
		expect(departures[0]?.journeyId).toBeUndefined();
	});

	describe("quai déplacé vers un arrêt provisoire", () => {
		const [closed, replacement] = ["NET:StopPoint:S1", "NET:StopPoint:PROV"];
		const station = { ...stopArea, stopRefs: [closed, replacement] };

		const relocatedJourney = (): DisposeableVehicleJourney => {
			const journey = trackedJourney("GPS");
			const [call, ...next] = journey.calls ?? [];
			if (call === undefined) throw new Error("No call");
			return {
				...journey,
				calls: [
					{ ...call, expectedTime: undefined, callStatus: "SKIPPED" },
					{ ...call, stopRef: replacement, callStatus: "UNSCHEDULED", temporary: true, relocated: true },
					...next,
				],
			};
		};

		const boardOf = (stopPointRef: string | undefined, departure: StopDeparture) => {
			vi.mocked(resolveStop).mockResolvedValueOnce({
				stopArea: station,
				stopPoint: undefined,
				stopPointRef,
				stopRefs: new Set(stopPointRef !== undefined ? [stopPointRef] : station.stopRefs),
			});
			return departuresWith(departure, relocatedJourney());
		};

		const skipped = () => providerDeparture({ callStatus: "SKIPPED" });
		const relocated = () =>
			providerDeparture({ stopRef: replacement, callStatus: "UNSCHEDULED", temporary: true, relocated: true });

		it("garde au quai délaissé la course suivie, non desservie", async () => {
			const departures = await boardOf(closed, skipped());

			expect(departures).toHaveLength(1);
			expect(departures[0]).toMatchObject({ stopRef: closed, tracked: true, callStatus: "SKIPPED" });
		});

		it.each([replacement, undefined])("n'annonce que l'arrêt provisoire au tableau de %s", async (stopPointRef) => {
			const departures = await boardOf(stopPointRef, relocated());

			expect(departures).toHaveLength(1);
			expect(departures[0]).toMatchObject({ stopRef: replacement, tracked: true, callStatus: "UNSCHEDULED" });
		});
	});
});
