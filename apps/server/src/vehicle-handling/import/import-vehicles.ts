import { sql } from "drizzle-orm";

import { database } from "../../core/database/database.js";
import { type NetworkEntity, type VehicleEntity, vehiclesTable } from "../../core/database/schema.js";
import { mapRowsToEntity } from "../../core/database/utils.js";
import { createReferenceCache, REFERENCE_CACHE_TTL_MS } from "./reference-cache.js";

const vehiclesCache = createReferenceCache<string, VehicleEntity>({
	ttlMs: REFERENCE_CACHE_TTL_MS,
	keyOf: (ref) => ref,
	keysOf: (vehicle) => [vehicle.ref],
});

export function importVehicles(network: NetworkEntity, vehicleRefs: Set<string>) {
	return vehiclesCache(network.id, vehicleRefs, async (unknownRefs) => {
		const rows = await database.execute(
			sql`SELECT * FROM public.import_vehicles(${network.id}::integer, ${JSON.stringify(unknownRefs)}::text::jsonb)`,
		);
		return mapRowsToEntity(vehiclesTable, rows);
	});
}
