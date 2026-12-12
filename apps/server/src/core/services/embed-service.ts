import { eq, inArray } from "drizzle-orm";

import { database } from "../database/database.js";
import { linesTable, networksTable } from "../database/schema.js";

export const EMBED_PATTERN = /\{\{\s*(network|line)\s*:\s*(\d+)\s*\}\}/g;

export async function resolveEmbeds(contents: (string | null)[]) {
	const networkIds = new Set<number>();
	const lineIds = new Set<number>();
	for (const content of contents) {
		for (const [, kind, id] of content?.matchAll(EMBED_PATTERN) ?? []) {
			(kind === "network" ? networkIds : lineIds).add(+id!);
		}
	}

	const [networks, lines] = await Promise.all([
		networkIds.size === 0
			? []
			: database
					.select({ id: networksTable.id, name: networksTable.name })
					.from(networksTable)
					.where(inArray(networksTable.id, [...networkIds])),
		lineIds.size === 0
			? []
			: database
					.select({ id: linesTable.id, number: linesTable.number, networkName: networksTable.name })
					.from(linesTable)
					.innerJoin(networksTable, eq(networksTable.id, linesTable.networkId))
					.where(inArray(linesTable.id, [...lineIds])),
	]);

	const networkNames = new Map(networks.map(({ id, name }) => [id, name]));
	const lineNames = new Map(lines.map(({ id, number, networkName }) => [id, `line ${number} (${networkName})`]));

	return (content: string | null) =>
		content?.replace(EMBED_PATTERN, (token, kind: string, id: string) => {
			const name = (kind === "network" ? networkNames : lineNames).get(+id);
			return name ?? token;
		}) ?? null;
}
