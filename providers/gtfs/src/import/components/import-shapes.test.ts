import { mkdtemp, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { describe, expect, it } from "vitest";

import { importShapes } from "./import-shapes.js";

async function writeShapes(lines: string[]) {
	const directory = await mkdtemp(join(tmpdir(), "gtfs-shapes-"));
	await writeFile(join(directory, "shapes.txt"), lines.join("\n"));
	return directory;
}

function distances(shape: { length: number; getPointDistanceTraveled(index: number): number | undefined }) {
	return Array.from({ length: shape.length }, (_, i) => shape.getPointDistanceTraveled(i));
}

describe("importShapes", () => {
	it("garde les distances fournies pour chaque point", async () => {
		const directory = await writeShapes([
			"shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence,shape_dist_traveled",
			"s,0,0,1,0",
			"s,0,0.01,2,1.1",
		]);

		const shape = (await importShapes(directory, {})).get("s")!;

		expect(distances(shape)).toEqual([0, 1.1]);
		expect(shape.recalculatedDistances).toBe(false);
	});

	it("calcule les distances quand la colonne manque", async () => {
		const directory = await writeShapes([
			"shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence",
			"s,0,0,1",
			"s,0,0.01,2",
		]);

		const shape = (await importShapes(directory, {})).get("s")!;

		expect(distances(shape)[0]).toBe(0);
		expect(distances(shape)[1]).toBeCloseTo(1112, 0);
		expect(shape.recalculatedDistances).toBe(true);
	});

	it("calcule les distances quand une cellule est vide plutôt que d'y lire zéro", async () => {
		const directory = await writeShapes([
			"shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence,shape_dist_traveled",
			"s,0,0,1,0",
			"s,0,0.01,2,",
			"s,0,0.02,3,2.2",
		]);

		const shape = (await importShapes(directory, {})).get("s")!;

		expect(distances(shape)[1]).toBeCloseTo(1112, 0);
		expect(distances(shape)[2]).toBeCloseTo(2224, 0);
		expect(shape.recalculatedDistances).toBe(true);
	});
});
