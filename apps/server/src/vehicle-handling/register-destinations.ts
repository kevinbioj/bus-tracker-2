import { sql } from "drizzle-orm";

import { database } from "../core/database/database.js";
import { lineDestinationsTable } from "../core/database/schema.js";
import type { DisposeableVehicleJourney } from "../core/journey.js";
import { useCache } from "../utils/use-cache.js";

const recentlyWritten = useCache<true>(60 * 60_000);

export async function registerDestinations(vehicleJourneys: DisposeableVehicleJourney[], now: Temporal.Instant) {
	const destinations = new Map<string, { lineId: number; destination: string }>();

	for (const vehicleJourney of vehicleJourneys) {
		const destination = vehicleJourney.destination?.trim();
		if (vehicleJourney.lineId === undefined || !destination) continue;

		const key = `${vehicleJourney.lineId}:${destination}`;
		if (recentlyWritten.get(key) === undefined) destinations.set(key, { lineId: vehicleJourney.lineId, destination });
	}

	if (destinations.size === 0) return;

	try {
		await database
			.insert(lineDestinationsTable)
			.values(Array.from(destinations.values(), (entry) => ({ ...entry, lastSeenAt: now })))
			.onConflictDoUpdate({
				target: [lineDestinationsTable.lineId, lineDestinationsTable.destination],
				set: { lastSeenAt: sql`excluded.last_seen_at` },
			});
	} catch (error) {
		console.error("✘ [Worker] Failed to register line destinations:", error);
		return;
	}

	for (const key of destinations.keys()) recentlyWritten.set(key, true);
}
