import { and, desc, gt, isNotNull, isNull, lte, or } from "drizzle-orm";

import { database } from "../database/database.js";
import { announcementsTable } from "../database/schema.js";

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
