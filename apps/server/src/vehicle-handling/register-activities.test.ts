import type { SQL } from "drizzle-orm";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

import type { DisposeableVehicleJourney } from "../core/journey.js";
import { executeRegistration } from "./execute-registration.js";
import { flushHeldActivities, registerActivities } from "./register-activities.js";

vi.mock("./execute-registration.js", () => ({ executeRegistration: vi.fn(async () => true) }));

const start = Date.parse("2026-12-23T07:00:00Z");
const at = (seconds: number) => new Date(start + seconds * 1000).toISOString();

const observe = (vehicleId: number, lineId: number, seconds: number) =>
	registerActivities([
		{
			vehicle: { id: vehicleId, number: "101" },
			lineId,
			position: { recordedAt: at(seconds) },
			serviceDate: "2026-12-23",
		},
	] as DisposeableVehicleJourney[]);

const flushAt = (seconds: number) => {
	vi.setSystemTime(start + seconds * 1000);
	return flushHeldActivities();
};

/** Écritures demandées à la base, sous la forme [ligne, secondes depuis le début]. */
const written = () =>
	vi.mocked(executeRegistration).mock.calls.flatMap(([query]) => {
		const payload = (query as SQL & { queryChunks: unknown[] }).queryChunks.find((chunk) => typeof chunk === "string");
		return (JSON.parse(payload as string) as { line_id: number; recorded_at: string }[]).map((activity) => [
			activity.line_id,
			(Date.parse(activity.recorded_at) - start) / 1000,
		]);
	});

describe("registerActivities", () => {
	beforeEach(() => {
		vi.useFakeTimers({ toFake: ["Date"], now: start });
		vi.mocked(executeRegistration).mockClear();
	});
	afterEach(() => {
		vi.useRealTimers();
	});

	it("finit par écrire l'arrivée au terminus survenue moins d'une minute après la dernière écriture", async () => {
		await observe(1, 15, 0);
		vi.setSystemTime(start + 30_000);
		await observe(1, 15, 30);
		vi.setSystemTime(start + 60_000);
		await observe(1, 15, 55);
		expect(written()).toEqual([[15, 0]]);

		await flushAt(90);
		expect(written()).toEqual([[15, 0]]);

		await flushAt(120);
		await flushAt(240);
		expect(written()).toEqual([
			[15, 0],
			[15, 55],
		]);
	});

	it("n'ajoute aucune écriture pour un véhicule qui roule", async () => {
		for (let seconds = 0; seconds <= 120; seconds += 30) {
			await flushAt(seconds);
			await observe(2, 15, seconds);
		}
		await flushAt(300);
		expect(written()).toEqual([
			[15, 0],
			[15, 60],
			[15, 120],
		]);
	});

	it("écrit la fin de l'activité même si le véhicule a changé de ligne", async () => {
		await observe(3, 15, 0);
		await observe(3, 15, 45);
		await observe(3, 16, 50);
		await flushAt(60);
		expect(written()).toEqual([
			[15, 0],
			[16, 50],
			[15, 45],
		]);
	});

	it("garde l'observation retenue quand son écriture échoue", async () => {
		await observe(4, 15, 0);
		await observe(4, 15, 45);
		vi.mocked(executeRegistration).mockResolvedValueOnce(false);
		await flushAt(60);
		await flushAt(90);
		expect(written()).toEqual([
			[15, 0],
			[15, 45],
			[15, 45],
		]);
	});
});
