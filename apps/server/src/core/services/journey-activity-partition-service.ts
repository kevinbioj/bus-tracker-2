import { sql } from "drizzle-orm";

import { database } from "../database/database.js";

const PARTITION_MAINTENANCE_INTERVAL_MS = 24 * 60 * 60_000;
const FIRST_PACK_DELAY_MS = 60_000;

export async function ensureJourneyActivityPartitions() {
	await database.execute(sql`SELECT ensure_journey_activity_partitions()`);
}

async function maintainJourneyActivityPartitions() {
	await ensureJourneyActivityPartitions();
	const packed = await database.execute<{ partition: string }>(
		sql`SELECT partition FROM pack_journey_activity_partitions() AS partition`,
	);
	for (const { partition } of packed) console.log("► Packed journey activity partition %s.", partition);
}

export function startJourneyActivityPartitionService() {
	const run = () => {
		maintainJourneyActivityPartitions().catch((error) => {
			console.error("✘ Failed to maintain journey activity partitions:", error instanceof Error ? error.stack : error);
		});
	};

	setTimeout(run, FIRST_PACK_DELAY_MS).unref();
	setInterval(run, PARTITION_MAINTENANCE_INTERVAL_MS).unref();
}
