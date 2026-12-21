import { and, asc, eq, inArray } from "drizzle-orm";

import { database } from "../database/database.js";
import { lineActivitiesTable, vehiclesTable } from "../database/schema.js";
import { ONLINE_SIGHTING_MAX_AGE_MS } from "../store/journey-store.js";
import { findActiveDays } from "./line-activity-service.js";

type LineVehicleAssignments = {
	activeDays: string[];
	vehicles: {
		id: number;
		number: string;
		designation: string | null;
		activities: { startedAt: Temporal.Instant; endedAt: Temporal.Instant | null }[];
	}[];
};

export async function findLineVehicleAssignments(lineId: number, date: Temporal.PlainDate) {
	const lineActivities = await database
		.select({
			vehicleId: lineActivitiesTable.vehicleId,
			startedAt: lineActivitiesTable.startedAt,
			endedAt: lineActivitiesTable.updatedAt,
		})
		.from(lineActivitiesTable)
		.where(and(eq(lineActivitiesTable.lineId, lineId), eq(lineActivitiesTable.serviceDate, date.toString())))
		.orderBy(asc(lineActivitiesTable.startedAt));

	const lineActivitiesByVehicleId = Map.groupBy(lineActivities, (lineActivity) => lineActivity.vehicleId);

	let vehicles: LineVehicleAssignments["vehicles"] = [];

	if (lineActivitiesByVehicleId.size > 0) {
		const vehicleData = await database
			.select({ id: vehiclesTable.id, number: vehiclesTable.number, designation: vehiclesTable.designation })
			.from(vehiclesTable)
			.where(inArray(vehiclesTable.id, Array.from(lineActivitiesByVehicleId.keys())));

		const now = Temporal.Now.instant();
		vehicles = vehicleData.map((vehicle) => ({
			...vehicle,
			activities: (lineActivitiesByVehicleId.get(vehicle.id) ?? []).map((lineActivity) => ({
				startedAt: lineActivity.startedAt,
				endedAt:
					now.since(lineActivity.endedAt).total("milliseconds") >= ONLINE_SIGHTING_MAX_AGE_MS
						? lineActivity.endedAt
						: null,
			})),
		}));
	}

	const activeDays = await findActiveDays({ lineId }, date);

	return { activeDays, vehicles } satisfies LineVehicleAssignments;
}
