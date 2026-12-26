import { decodeLinePath, type EncodedLinePath, type LinePath, toLinePathRef } from "@bus-tracker/contracts";
import { and, eq, inArray, isNull } from "drizzle-orm";

import { type Bounds, boundsOf } from "../../utils/geo.js";
import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { linesTable } from "../database/schema.js";
import { assertRedisConnected, redis } from "../redis.js";
import { findActiveMonths, findLatestServiceDate } from "./line-activity-service.js";

const lineDetailsCache = useCache<LineDetails | null>(60_000, 1_024);
const linePathCache = useCache<LinePath | null>(60_000, 1_024);
const pathBoundsCache = useCache<Bounds | null>(600_000, 1_024);

/** Lire tous les tracés d'un grand réseau d'un coup bloquerait le thread, qui sert aussi le temps réel. */
const PATHS_PER_READ = 25;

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

	// Chaque version d'encodage a sa propre précision : les segments ne sont dédoublonnés qu'entre
	// tracés de même version.
	const encodedSegments = new Map<EncodedLinePath["v"], Set<string>>();

	for (const encodedPath of await readEncodedPaths(refs)) {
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

async function readEncodedPaths(lineRefs: string[]) {
	const rawPaths = await redis.mget(...lineRefs.map(toLinePathRef));
	return rawPaths.flatMap((rawPath) => {
		if (rawPath === null) return [];
		const encodedPath = JSON.parse(rawPath) as EncodedLinePath;
		return (encodedPath.v === 1 || encodedPath.v === 2) && Array.isArray(encodedPath.segments) ? [encodedPath] : [];
	});
}

/** Emprise des tracés connus d'un réseau, ou de certaines de ses lignes. */
export async function findPathBounds(networkId: number, lineIds?: number[]) {
	const key = [networkId, ...(lineIds ?? []).toSorted((a, b) => a - b)].join(",");
	const cached = pathBoundsCache.get(key);
	if (cached === undefined) assertRedisConnected("Paths");
	return (
		(await pathBoundsCache.getOrLoad(key, async () => (await loadPathBounds(networkId, lineIds)) ?? null)) ?? undefined
	);
}

async function loadPathBounds(networkId: number, lineIds: number[] | undefined) {
	const lines = await database
		.select({ references: linesTable.references })
		.from(linesTable)
		.where(
			and(
				eq(linesTable.networkId, networkId),
				lineIds !== undefined ? inArray(linesTable.id, lineIds) : isNull(linesTable.archivedAt),
			),
		);
	const refs = [...new Set(lines.flatMap(({ references }) => references ?? []))];

	let bounds: Bounds | undefined;
	for (let index = 0; index < refs.length; index += PATHS_PER_READ) {
		const paths = await readEncodedPaths(refs.slice(index, index + PATHS_PER_READ));
		for (const path of paths) bounds = boundsOf(decodeLinePath(path).segments.flat(), bounds);
	}
	return bounds;
}
