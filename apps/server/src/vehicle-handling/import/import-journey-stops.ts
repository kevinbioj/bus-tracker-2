import { sql } from "drizzle-orm";

import { database } from "../../core/database/database.js";
import { journeyStopsTable } from "../../core/database/schema.js";
import { mapRowsToEntity } from "../../core/database/utils.js";
import { createReferenceCache } from "./reference-cache.js";

export type JourneyStopKey = { ref: string; name: string };

const keyOf = ({ ref, name }: JourneyStopKey) => `${ref}|${name}`;

const journeyStopsCache = createReferenceCache<JourneyStopKey, { key: string; id: number }>({
	ttlMs: 6 * 60 * 60_000,
	keyOf,
	keysOf: ({ key }) => [key],
});

export async function importJourneyStops(networkId: number, stops: JourneyStopKey[]) {
	const ids = await journeyStopsCache(networkId, stops, async (unknownStops) => {
		const rows = await database.execute(
			sql`SELECT * FROM public.import_journey_stops(${networkId}::integer, ${JSON.stringify(unknownStops)}::text::jsonb)`,
		);
		return mapRowsToEntity(journeyStopsTable, rows).map((stop) => ({ key: keyOf(stop), id: stop.id }));
	});
	return (ref: string, name: string) => ids.get(keyOf({ ref, name }))?.id;
}
