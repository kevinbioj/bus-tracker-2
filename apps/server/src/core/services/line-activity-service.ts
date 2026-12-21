import { and, asc, desc, eq, gte, lt, sql } from "drizzle-orm";

import { database } from "../database/database.js";
import { lineActivitiesTable } from "../database/schema.js";

type ActivityScope = { lineId: number } | { vehicleId: number };

const columnOf = (scope: ActivityScope) =>
	"lineId" in scope
		? { column: lineActivitiesTable.lineId, name: "line_id", id: scope.lineId }
		: { column: lineActivitiesTable.vehicleId, name: "vehicle_id", id: scope.vehicleId };

/**
 * Début de l'activité en cours de chaque véhicule sur sa ligne : la dernière démarrée du couple, ses
 * activités se succédant sans se chevaucher. Une recherche par couple, servie par l'index
 * (vehicle_id, line_id, started_at).
 */
export async function findActivityStarts(pairs: { vehicleId: number; lineId: number }[]) {
	const starts = new Map<number, Temporal.Instant>();
	if (pairs.length === 0) return starts;

	const input = JSON.stringify(pairs.map(({ vehicleId, lineId }) => ({ vehicle_id: vehicleId, line_id: lineId })));
	const rows = await database.execute<{ vehicle_id: number; started_at: Date }>(sql`
		SELECT p.vehicle_id, la.started_at
		FROM jsonb_to_recordset(${input}::text::jsonb) AS p(vehicle_id integer, line_id integer)
		CROSS JOIN LATERAL (
			SELECT started_at
			FROM line_activity
			WHERE vehicle_id = p.vehicle_id AND line_id = p.line_id
			ORDER BY started_at DESC
			LIMIT 1
		) la
	`);

	for (const row of rows) {
		starts.set(row.vehicle_id, lineActivitiesTable.startedAt.mapFromDriverValue(row.started_at) as Temporal.Instant);
	}
	return starts;
}

export async function findActiveMonths(scope: ActivityScope) {
	const { name, id } = columnOf(scope);
	const rows = await database.execute<{ month: string }>(sql`
		WITH RECURSIVE months(month) AS (
			SELECT date_trunc('month', min(service_date))::date
			FROM line_activity
			WHERE ${sql.identifier(name)} = ${id}
			UNION ALL
			SELECT (
				SELECT date_trunc('month', min(la.service_date))::date
				FROM line_activity la
				WHERE la.${sql.identifier(name)} = ${id} AND la.service_date >= (m.month + interval '1 month')::date
			)
			FROM months m
			WHERE m.month IS NOT NULL
		)
		SELECT to_char(month, 'YYYY-MM') AS month FROM months WHERE month IS NOT NULL
	`);
	return rows.map(({ month }) => month);
}

// Bornes du mois plutôt qu'un EXTRACT : l'index peut alors servir.
export async function findActiveDays(scope: ActivityScope, date: Temporal.PlainDate) {
	const { column, id } = columnOf(scope);
	const monthStart = date.with({ day: 1 });
	const rows = await database
		.select({ serviceDate: lineActivitiesTable.serviceDate })
		.from(lineActivitiesTable)
		.where(
			and(
				eq(column, id),
				gte(lineActivitiesTable.serviceDate, monthStart.toString()),
				lt(lineActivitiesTable.serviceDate, monthStart.add({ months: 1 }).toString()),
			),
		)
		.groupBy(lineActivitiesTable.serviceDate)
		.orderBy(asc(lineActivitiesTable.serviceDate));
	return rows.map(({ serviceDate }) => serviceDate);
}

export async function findLatestServiceDate(scope: ActivityScope) {
	const { column, id } = columnOf(scope);
	const [latest] = await database
		.select({ serviceDate: lineActivitiesTable.serviceDate })
		.from(lineActivitiesTable)
		.where(eq(column, id))
		.orderBy(desc(lineActivitiesTable.serviceDate))
		.limit(1);
	return latest?.serviceDate;
}
