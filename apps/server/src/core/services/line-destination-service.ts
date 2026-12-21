import { and, eq, gte, lt, sql } from "drizzle-orm";

import { schedulePeriodicTask } from "../../utils/periodic-task.js";
import { database } from "../database/database.js";
import { lineDestinationsTable } from "../database/schema.js";
import { journeysOfLine } from "../store/journey-store.js";

const lineDestinationRetentionCutoff = sql`NOW() - INTERVAL '7 days'`;

export async function findRecentLineDestinations(lineId: number) {
	const rows = await database
		.select({ destination: lineDestinationsTable.destination })
		.from(lineDestinationsTable)
		.where(
			and(
				eq(lineDestinationsTable.lineId, lineId),
				gte(lineDestinationsTable.lastSeenAt, lineDestinationRetentionCutoff),
			),
		);

	const destinations = new Set(rows.map(({ destination }) => destination));
	for (const journey of journeysOfLine(lineId)) {
		const destination = journey.destination?.trim();
		if (destination) destinations.add(destination);
	}

	return Array.from(destinations).toSorted((a, b) => a.localeCompare(b));
}

async function sweepExpiredLineDestinations() {
	const deletedDestinations = await database
		.delete(lineDestinationsTable)
		.where(lt(lineDestinationsTable.lastSeenAt, lineDestinationRetentionCutoff))
		.returning({ lineId: lineDestinationsTable.lineId });

	console.log("► Swept %d expired line destinations.", deletedDestinations.length);
}

export async function startLineDestinationCleanup() {
	await sweepExpiredLineDestinations();
	schedulePeriodicTask("sweep expired line destinations", sweepExpiredLineDestinations, { intervalMs: 60 * 60_000 });
}
