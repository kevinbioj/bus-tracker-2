import { and, between, eq } from "drizzle-orm";

import { database } from "../database/database.js";
import { lineActivitiesTable } from "../database/schema.js";
import type { DisposeableVehicleJourney } from "../journey.js";
import { findOnlineLineId } from "../store/journey-store.js";
import { findActivityStarts } from "./line-activity-service.js";

type VehicleActivityTimeline = {
	date: Temporal.PlainDate;
	activities: { type: "LINE_ACTIVITY"; lineId: number; startedAt: string; updatedAt: string }[];
}[];

export async function findVehicleActivityTimeline(
	vehicleId: number,
	month: Temporal.PlainYearMonth,
	timezone: string,
): Promise<VehicleActivityTimeline> {
	const lineActivityList = await database
		.select()
		.from(lineActivitiesTable)
		.where(
			and(
				eq(lineActivitiesTable.vehicleId, vehicleId),
				between(
					lineActivitiesTable.serviceDate,
					month.toPlainDate({ day: 1 }).toString(),
					month.toPlainDate({ day: month.daysInMonth }).toString(),
				),
			),
		);

	const lineActivitiesByDay = Map.groupBy(lineActivityList, (lineActivity) => lineActivity.serviceDate);

	const toLocal = (instant: Temporal.Instant) =>
		instant.toZonedDateTimeISO(timezone).toString({ timeZoneName: "never" });

	return [...lineActivitiesByDay.keys()]
		.map((date) => Temporal.PlainDate.from(date))
		.toSorted((a, b) => Temporal.PlainDate.compare(b, a))
		.map((date) => ({
			date,
			activities: (lineActivitiesByDay.get(date.toString()) ?? [])
				.map((lineActivity) => ({
					type: "LINE_ACTIVITY" as const,
					lineId: lineActivity.lineId,
					startedAt: toLocal(lineActivity.startedAt),
					updatedAt: toLocal(lineActivity.updatedAt),
				}))
				.toSorted((a, b) => b.startedAt.localeCompare(a.startedAt)),
		}));
}

export async function findVehicleActivities(vehicles: { id: number; lastSeenAt: Temporal.Instant | null }[]) {
	const onlineLineIds = new Map<number, number>();
	for (const vehicle of vehicles) {
		const lineId = findOnlineLineId(vehicle.id);
		if (lineId !== undefined) onlineLineIds.set(vehicle.id, lineId);
	}

	const activityStarts = await findActivityStarts(
		Array.from(onlineLineIds, ([vehicleId, lineId]) => ({ vehicleId, lineId })),
	);

	return new Map(
		vehicles.map((vehicle) => {
			const lineId = onlineLineIds.get(vehicle.id);
			return [
				vehicle.id,
				{
					status: lineId !== undefined ? ("online" as const) : ("offline" as const),
					since: (lineId !== undefined ? activityStarts.get(vehicle.id) : undefined) ?? vehicle.lastSeenAt,
					lineId,
				},
			];
		}),
	);
}

export function markerOf(journey: DisposeableVehicleJourney | undefined) {
	if (journey === undefined) return {};
	const { latitude, longitude } = journey.position;
	return { markerId: journey.id, position: { latitude, longitude } };
}
