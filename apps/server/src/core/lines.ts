import { gt, isNull, or, sql } from "drizzle-orm";

import { type LineEntity, linesTable } from "./database/schema.js";

export const compareLineNumbers = (a: string, b: string) => a.localeCompare(b, undefined, { numeric: true });

export const compareLines = (
	a: Pick<LineEntity, "sortOrder" | "number">,
	b: Pick<LineEntity, "sortOrder" | "number">,
) =>
	(a.sortOrder ?? Number.MAX_SAFE_INTEGER) - (b.sortOrder ?? Number.MAX_SAFE_INTEGER) ||
	compareLineNumbers(a.number, b.number);

/** Une ligne dont l'archivage est programmé reste en service jusqu'à sa date. */
export const isActiveLine = ({ archivedAt }: Pick<LineEntity, "archivedAt">) =>
	archivedAt === null || Temporal.Instant.compare(Temporal.Now.instant(), archivedAt) < 0;

export const activeLineCondition = () =>
	or(isNull(linesTable.archivedAt), gt(linesTable.archivedAt, sql`NOW() AT TIME ZONE 'UTC'`));
