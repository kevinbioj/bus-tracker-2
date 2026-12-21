import { sql } from "drizzle-orm";

import { schedulePeriodicTask } from "../../utils/periodic-task.js";
import { database } from "../database/database.js";

async function ensureJourneyActivityPartitions() {
	await database.execute(sql`SELECT ensure_journey_activity_partitions()`);
}

async function maintainJourneyActivityPartitions() {
	await ensureJourneyActivityPartitions();
	const packed = await database.execute<{ partition: string }>(
		sql`SELECT partition FROM pack_journey_activity_partitions() AS partition`,
	);
	for (const { partition } of packed) console.log("► Packed journey activity partition %s.", partition);
}

export async function startJourneyActivityPartitionMaintenance() {
	await ensureJourneyActivityPartitions();
	schedulePeriodicTask("maintain journey activity partitions", maintainJourneyActivityPartitions, {
		intervalMs: 24 * 60 * 60_000,
		firstDelayMs: 60_000,
	});
}
