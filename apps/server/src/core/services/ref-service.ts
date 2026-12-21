import { arrayOverlaps, eq, inArray } from "drizzle-orm";
import { createRefResolver } from "../../utils/create-ref-resolver.js";
import { useCache } from "../../utils/use-cache.js";
import { database } from "../database/database.js";
import { linesTable, networksTable } from "../database/schema.js";
import { isActiveLine } from "../lines.js";

export type ResolvedLine = { id: number; networkId: number };

const refsByLineId = useCache<string[]>(30 * 60_000);

/** Identifiants de réseau par référence : les fiches ne portent que la référence, le provider ignorant la base. */
export const resolveNetworkIds = createRefResolver(async (refs) => {
	const networks = await database
		.select({ id: networksTable.id, ref: networksTable.ref })
		.from(networksTable)
		.where(inArray(networksTable.ref, refs));
	return new Map(networks.map(({ id, ref }) => [ref, id]));
});

/** Ligne par référence. Une référence partagée par plusieurs lignes désigne celle qui n'est pas archivée. */
export const resolveLineRefs = createRefResolver<ResolvedLine>(async (refs) => {
	const lines = await database
		.select({
			id: linesTable.id,
			networkId: linesTable.networkId,
			references: linesTable.references,
			archivedAt: linesTable.archivedAt,
		})
		.from(linesTable)
		// Les références de ligne portent leur réseau en préfixe : elles suffisent à la désigner.
		.where(arrayOverlaps(linesTable.references, refs));

	const resolved = new Map<string, ResolvedLine>();
	for (const ref of refs) {
		const candidates = lines.filter(({ references }) => references?.includes(ref));
		const line =
			candidates.find(isActiveLine) ??
			candidates.toSorted((a, b) => b.archivedAt!.epochMilliseconds - a.archivedAt!.epochMilliseconds).at(0);
		if (line !== undefined) resolved.set(ref, { id: line.id, networkId: line.networkId });
	}
	return resolved;
});

/**
 * Références d'une ligne, sous la forme des `lineRef` des passages et des `lineRefs` des stations.
 * Une ligne inconnue n'en a aucune : rien ne s'y rapporte.
 */
export async function findLineRefs(lineId: number) {
	let refs = refsByLineId.get(String(lineId));
	if (refs === undefined) {
		const [line] = await database
			.select({ references: linesTable.references })
			.from(linesTable)
			.where(eq(linesTable.id, lineId));
		refs = line?.references ?? [];
		if (refs.length > 0) refsByLineId.set(String(lineId), refs);
	}
	return refs;
}

export async function findLinesRefs(lineIds: number[]) {
	return (await Promise.all(lineIds.map(findLineRefs))).flat();
}
