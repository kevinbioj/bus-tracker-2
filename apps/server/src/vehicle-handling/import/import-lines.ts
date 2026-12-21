import type { VehicleJourneyLine } from "@bus-tracker/contracts";
import { sql } from "drizzle-orm";

import { database } from "../../core/database/database.js";
import { type LineEntity, linesTable, type NetworkEntity } from "../../core/database/schema.js";
import { mapRowsToEntity } from "../../core/database/utils.js";
import { createReferenceCache, REFERENCE_CACHE_TTL_MS } from "./reference-cache.js";

const linesCache = createReferenceCache<VehicleJourneyLine, LineEntity>({
	ttlMs: REFERENCE_CACHE_TTL_MS,
	keyOf: (line) => line.ref,
	// Une ligne répond de toutes ses références, pas seulement de celles demandées.
	keysOf: (line) => line.references ?? [],
});

export function importLines(network: NetworkEntity, linesData: VehicleJourneyLine[], recordedAt: Temporal.Instant) {
	return linesCache(network.id, linesData, async (unknownLines) => {
		// Un seul paramètre, quelle que soit la taille du lot : le texte de la requête ne varie pas, et la
		// limite de paramètres d'une requête PostgreSQL ne peut pas être atteinte.
		// Clés attendues par `import_lines(integer, jsonb, timestamp)` (migration 0046).
		const input = JSON.stringify(
			unknownLines.map(({ ref, number, color, textColor, type }) => ({ ref, number, color, textColor, type })),
		);
		const rows = await database.execute(
			sql`SELECT * FROM public.import_lines(${network.id}::integer, ${input}::text::jsonb, ${recordedAt.toString()}::timestamp)`,
		);
		return mapRowsToEntity(linesTable, rows);
	});
}
