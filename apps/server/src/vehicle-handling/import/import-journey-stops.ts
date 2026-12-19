import { sql } from "drizzle-orm";

import { database } from "../../core/database/database.js";
import { journeyStopsTable } from "../../core/database/schema.js";
import { mapRowsToEntity } from "../../core/database/utils.js";
import { useCache } from "../../utils/use-cache.js";

const JOURNEY_STOP_CACHE_TTL_MS = 6 * 60 * 60_000;

const journeyStopIdCache = useCache<number>(JOURNEY_STOP_CACHE_TTL_MS);
const cacheKey = (networkId: number, ref: string, name: string) => `${networkId}|${ref}|${name}`;

export type JourneyStopKey = { ref: string; name: string };

export async function importJourneyStops(networkId: number, stops: JourneyStopKey[]) {
	const ids = new Map<string, number>();
	const unknown = new Map<string, JourneyStopKey>();

	for (const stop of stops) {
		const key = cacheKey(networkId, stop.ref, stop.name);
		const cached = journeyStopIdCache.get(key);
		if (cached !== undefined) ids.set(key, cached);
		else unknown.set(key, stop);
	}

	if (unknown.size > 0) {
		const rows = await database.execute(
			sql`SELECT * FROM public.import_journey_stops(${networkId}::integer, ${JSON.stringify([...unknown.values()])}::jsonb)`,
		);
		for (const stop of mapRowsToEntity(journeyStopsTable, rows)) {
			const key = cacheKey(networkId, stop.ref, stop.name);
			journeyStopIdCache.set(key, stop.id);
			ids.set(key, stop.id);
		}
	}

	return (ref: string, name: string) => ids.get(cacheKey(networkId, ref, name));
}
