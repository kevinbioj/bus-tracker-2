import { decodeLinePath, type EncodedLinePath, type LinePath, toLinePathRef } from "@bus-tracker/contracts";
import { eq } from "drizzle-orm";

import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { linesTable } from "../database/schema.js";
import { assertRedisConnected, redis } from "../redis.js";
import { findActiveMonths, findLatestServiceDate } from "./line-activity-service.js";

const lineDetailsCache = useCache<LineDetails | null>(60_000, 1_024);
const linePathCache = useCache<LinePath | null>(60_000, 1_024);

export async function findLineDetails(lineId: number) {
	const line = await lineDetailsCache.getOrLoad(String(lineId), async () => (await loadLineDetails(lineId)) ?? null);
	return line ?? undefined;
}

async function loadLineDetails(lineId: number) {
	const [line] = await database.select().from(linesTable).where(eq(linesTable.id, lineId));
	if (line === undefined) return undefined;

	const [activeMonths, latestServiceDate] = await Promise.all([
		findActiveMonths({ lineId }),
		findLatestServiceDate({ lineId }),
	]);
	return { ...line, activeMonths, latestServiceDate: latestServiceDate ?? null };
}

export type LineDetails = NonNullable<Awaited<ReturnType<typeof loadLineDetails>>>;

export async function findLinePath(line: { id: number; references: string[] | null }) {
	const key = String(line.id);
	if (!redis.connected) {
		const cached = linePathCache.get(key);
		if (cached === undefined) assertRedisConnected("Paths");
		return cached ?? undefined;
	}
	return (await linePathCache.getOrLoad(key, async () => (await loadLinePath(line)) ?? null)) ?? undefined;
}

async function loadLinePath(line: { references: string[] | null }) {
	const refs = line.references ?? [];
	if (refs.length === 0) return undefined;

	const rawPaths = await redis.mget(...refs.map(toLinePathRef));
	// Chaque version d'encodage a sa propre précision : les segments ne sont dédoublonnés qu'entre
	// tracés de même version.
	const encodedSegments = new Map<EncodedLinePath["v"], Set<string>>();

	for (const rawPath of rawPaths) {
		if (rawPath === null) continue;

		const encodedPath = JSON.parse(rawPath) as EncodedLinePath;
		if ((encodedPath.v !== 1 && encodedPath.v !== 2) || !Array.isArray(encodedPath.segments)) continue;

		let segments = encodedSegments.get(encodedPath.v);
		if (segments === undefined) {
			segments = new Set();
			encodedSegments.set(encodedPath.v, segments);
		}
		for (const segment of encodedPath.segments) segments.add(segment);
	}

	if (encodedSegments.size === 0) return undefined;

	return {
		segments: Array.from(encodedSegments).flatMap(
			([v, segments]) => decodeLinePath({ v, segments: Array.from(segments) }).segments,
		),
	} satisfies LinePath;
}
