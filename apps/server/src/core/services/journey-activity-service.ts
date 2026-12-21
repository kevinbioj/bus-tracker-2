import { localIdOf } from "@bus-tracker/contracts";
import { and, asc, eq, inArray, sql } from "drizzle-orm";
import { alias, type SelectedFields } from "drizzle-orm/pg-core";

import { fromServiceMinute } from "../../utils/service-minutes.js";
import { database } from "../database/database.js";
import { journeyActivitiesTable, journeyStopsTable, lineActivitiesTable } from "../database/schema.js";
import { directionOfId, tripIdOf } from "../journey.js";
import { journeyOfVehicle } from "../store/journey-store.js";
import { findActiveDays } from "./line-activity-service.js";

const originStops = alias(journeyStopsTable, "origin_stop");
const terminusStops = alias(journeyStopsTable, "terminus_stop");

const journeySummaryColumns = {
	id: journeyActivitiesTable.id,
	vehicleId: journeyActivitiesTable.vehicleId,
	lineId: journeyActivitiesTable.lineId,
	serviceDate: journeyActivitiesTable.serviceDate,
	tripId: journeyActivitiesTable.tripId,
	directionId: journeyActivitiesTable.directionId,
	voitureNumber: journeyActivitiesTable.voitureNumber,
	originName: originStops.name,
	departureMinute: journeyActivitiesTable.departureMinute,
	terminusName: terminusStops.name,
	arrivalMinute: journeyActivitiesTable.arrivalMinute,
	firstSeenMinute: journeyActivitiesTable.firstSeenMinute,
	lastSeenMinute: journeyActivitiesTable.lastSeenMinute,
	hasCalls: sql<boolean>`(${journeyActivitiesTable.callOrders} IS NOT NULL)`,
};

type JourneySummaryRow = {
	id: number;
	vehicleId: number;
	lineId: number;
	serviceDate: string;
	tripId: string;
	directionId: number | null;
	voitureNumber: string | null;
	originName: string | null;
	departureMinute: number | null;
	terminusName: string | null;
	arrivalMinute: number | null;
	firstSeenMinute: number;
	lastSeenMinute: number;
	hasCalls: boolean;
};

type JourneyActivitySummary = ReturnType<typeof toJourneySummary>;

const selectJourneySummaries = <Extra extends SelectedFields = Record<never, never>>(extraColumns = {} as Extra) =>
	database
		.select({ ...journeySummaryColumns, ...extraColumns })
		.from(journeyActivitiesTable)
		.leftJoin(originStops, eq(originStops.id, journeyActivitiesTable.originStopId))
		.leftJoin(terminusStops, eq(terminusStops.id, journeyActivitiesTable.terminusStopId));

function isOngoing(row: { vehicleId: number; tripId: string }) {
	const journeyRef = journeyOfVehicle(row.vehicleId)?.journeyRef;
	return journeyRef !== undefined && tripIdOf(journeyRef) === row.tripId;
}

const toInstant = (serviceDate: string, minute: number | null) =>
	minute === null ? null : fromServiceMinute(serviceDate, minute);

function toJourneySummary(row: JourneySummaryRow, ongoing: boolean) {
	return {
		id: row.id,
		lineId: row.lineId,
		tripId: row.tripId,
		direction: directionOfId(row.directionId),
		voitureNumber: row.voitureNumber,
		origin: { name: row.originName, aimedTime: toInstant(row.serviceDate, row.departureMinute) },
		terminus: { name: row.terminusName, aimedTime: toInstant(row.serviceDate, row.arrivalMinute) },
		startedAt: fromServiceMinute(row.serviceDate, row.firstSeenMinute),
		updatedAt: fromServiceMinute(row.serviceDate, row.lastSeenMinute),
		ongoing,
		hasCalls: row.hasCalls,
	};
}

const byDeparture = (a: JourneySummaryRow, b: JourneySummaryRow) =>
	(a.departureMinute ?? a.firstSeenMinute) - (b.departureMinute ?? b.firstSeenMinute);

export async function findVehicleDay(vehicleId: number, date: Temporal.PlainDate) {
	const [activeDays, journeyRows, lineActivityRows] = await Promise.all([
		findActiveDays({ vehicleId }, date),
		selectJourneySummaries().where(
			and(eq(journeyActivitiesTable.vehicleId, vehicleId), eq(journeyActivitiesTable.serviceDate, date.toString())),
		),
		database
			.select({
				lineId: lineActivitiesTable.lineId,
				startedAt: lineActivitiesTable.startedAt,
				updatedAt: lineActivitiesTable.updatedAt,
			})
			.from(lineActivitiesTable)
			.where(and(eq(lineActivitiesTable.vehicleId, vehicleId), eq(lineActivitiesTable.serviceDate, date.toString())))
			.orderBy(asc(lineActivitiesTable.startedAt)),
	]);

	return {
		activeDays,
		journeys: journeyRows.toSorted((a, b) => byDeparture(b, a)).map((row) => toJourneySummary(row, isOngoing(row))),
		lineActivities: lineActivityRows,
	};
}

export async function findLineJourneysByVehicle(lineId: number, vehicleIds: number[], date: Temporal.PlainDate) {
	if (vehicleIds.length === 0) return new Map<number, JourneyActivitySummary[]>();

	const rows = await selectJourneySummaries().where(
		and(
			eq(journeyActivitiesTable.lineId, lineId),
			eq(journeyActivitiesTable.serviceDate, date.toString()),
			inArray(journeyActivitiesTable.vehicleId, vehicleIds),
		),
	);

	const journeysByVehicle = new Map<number, JourneyActivitySummary[]>();
	for (const row of rows.toSorted(byDeparture)) {
		const journeys = journeysByVehicle.get(row.vehicleId) ?? [];
		journeys.push(toJourneySummary(row, isOngoing(row)));
		journeysByVehicle.set(row.vehicleId, journeys);
	}
	return journeysByVehicle;
}

type JourneyActivityCallStatus = "OBSERVED" | "UNKNOWN" | "PENDING";

export async function findJourneyActivity(id: number) {
	const [summary] = await selectJourneySummaries({
		callOrders: journeyActivitiesTable.callOrders,
		callStopIds: journeyActivitiesTable.callStopIds,
		callAimedMinutes: journeyActivitiesTable.callAimedMinutes,
		callObservedMinutes: journeyActivitiesTable.callObservedMinutes,
		callSkippedOrders: journeyActivitiesTable.callSkippedOrders,
		passedUntilOrder: journeyActivitiesTable.passedUntilOrder,
	}).where(eq(journeyActivitiesTable.id, id));
	if (summary === undefined) return;

	const ongoing = isOngoing(summary);

	const orders = summary.callOrders ?? [];
	const stopIds = summary.callStopIds ?? [];
	const stops =
		stopIds.length > 0
			? new Map(
					(
						await database
							.select({ id: journeyStopsTable.id, ref: journeyStopsTable.ref, name: journeyStopsTable.name })
							.from(journeyStopsTable)
							.where(inArray(journeyStopsTable.id, [...new Set(stopIds)]))
					).map((stop) => [stop.id, stop]),
				)
			: new Map<number, { id: number; ref: string; name: string }>();
	const skipped = new Set(summary.callSkippedOrders ?? []);

	const callList = orders.map((order, index) => {
		const stop = stops.get(stopIds[index]!);
		const observed = summary.callObservedMinutes?.[index] ?? null;
		const passed = summary.passedUntilOrder !== null && order <= summary.passedUntilOrder;
		const reachedBeforeEnd = !ongoing && observed !== null && observed <= summary.lastSeenMinute;

		const [minute, status]: [number | null, JourneyActivityCallStatus] =
			passed && observed !== null
				? [observed, "OBSERVED"]
				: !passed && reachedBeforeEnd
					? [observed, "OBSERVED"]
					: passed || !ongoing
						? [null, "UNKNOWN"]
						: [null, "PENDING"];

		const stopRef = stop?.ref ?? "";
		return {
			order,
			stopRef,
			stopId: localIdOf(stopRef, "StopPoint") ?? stopRef,
			stopName: stop?.name ?? "",
			callStatus: skipped.has(order) ? ("SKIPPED" as const) : ("SCHEDULED" as const),
			aimedTime: fromServiceMinute(summary.serviceDate, summary.callAimedMinutes?.[index] ?? 0),
			realTime: toInstant(summary.serviceDate, minute),
			realTimeStatus: status,
		};
	});

	return {
		...toJourneySummary(summary, ongoing),
		serviceDate: summary.serviceDate,
		calls: callList,
	};
}
