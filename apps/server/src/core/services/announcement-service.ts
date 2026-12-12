import { and, desc, eq, gt, inArray, isNotNull, isNull, lte, or } from "drizzle-orm";

import { database } from "../database/database.js";
import { announcementsTable, linesTable, networksTable } from "../database/schema.js";

export const ANNOUNCEMENT_EMBED_PATTERN = /\{\{\s*(network|line)\s*:\s*(\d+)\s*\}\}/g;

export function findVisibleAnnouncements(limit?: number) {
	const now = Temporal.Now.instant();
	const query = database
		.select()
		.from(announcementsTable)
		.where(
			and(
				isNotNull(announcementsTable.publishedAt),
				lte(announcementsTable.publishedAt, now),
				or(isNull(announcementsTable.expiresAt), gt(announcementsTable.expiresAt, now)),
			),
		)
		.orderBy(desc(announcementsTable.publishedAt));
	return limit === undefined ? query : query.limit(limit);
}

export async function resolveAnnouncementEmbeds(contents: (string | null)[]) {
	const networkIds = new Set<number>();
	const lineIds = new Set<number>();
	for (const content of contents) {
		for (const [, kind, id] of content?.matchAll(ANNOUNCEMENT_EMBED_PATTERN) ?? []) {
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
		content?.replace(ANNOUNCEMENT_EMBED_PATTERN, (token, kind: string, id: string) => {
			const name = (kind === "network" ? networkNames : lineNames).get(+id);
			return name ?? token;
		}) ?? null;
}
