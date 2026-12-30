import { getVehicleJourneyPositionType, vehicleJourneyPositionTypes } from "@bus-tracker/contracts";
import { inArray } from "drizzle-orm";
import { Hono } from "hono";
import * as z from "zod";

import { database } from "../core/database/database.js";
import { vehiclesTable } from "../core/database/schema.js";
import { directionIdOf, effectiveTime } from "../core/journey.js";
import { compareLineNumbers } from "../core/lines.js";
import { findGirouette } from "../core/services/girouette-service.js";
import { findLineJourneysByVehicle } from "../core/services/journey-activity-service.js";
import { findActivityStarts } from "../core/services/line-activity-service.js";
import { findLineVehicleAssignments } from "../core/services/line-assignment-service.js";
import { findRecentLineDestinations } from "../core/services/line-destination-service.js";
import { findLineDetails, findLinePath } from "../core/services/line-details-service.js";
import { findJourneyAlerts, findLineAlerts } from "../core/services/service-alert-service.js";
import { markerOf } from "../core/services/vehicle-activity-service.js";
import { journeysOfLine } from "../core/store/journey-store.js";
import { orNotFound } from "../utils/http-errors.js";
import {
	createParamValidator,
	createQueryValidator,
	idSchema,
	journeyDateQueryShape,
} from "../utils/validator-helpers.js";

const lineParams = createParamValidator(z.object({ id: idSchema }));

const findLine = async (id: number) => orNotFound(await findLineDetails(id), `No line found with id '${id}'.`);

const getLineOnlineJourneysQuerySchema = z.object({
	positionTypes: z
		.string()
		.optional()
		.transform((value) => (value !== undefined ? value.split(",") : undefined))
		.pipe(z.array(z.enum(vehicleJourneyPositionTypes)).optional()),
});

const directionSchema = z.enum(["OUTBOUND", "INBOUND"]).optional();

const getJourneyAlertsQuerySchema = z.object({ ...journeyDateQueryShape, direction: directionSchema });

const getLineGirouetteQuerySchema = z.object({
	direction: directionSchema,
	destination: z.string().max(512).optional(),
});

const getLineVehicleAssignmentsQuerySchema = z.object({
	date: z.string().transform((value) => Temporal.PlainDate.from(value)),
});

export const lineRoutes = new Hono()
	.get("/lines/:id", lineParams, async (c) => c.json(await findLine(c.req.valid("param").id)))
	.get("/lines/:id/alerts", lineParams, async (c) => {
		const line = await findLine(c.req.valid("param").id);
		return c.json({ items: await findLineAlerts(line), at: Temporal.Now.instant() });
	})
	.get("/lines/:id/journey-alerts", lineParams, createQueryValidator(getJourneyAlertsQuerySchema), async (c) => {
		const { id: lineId, networkId } = await findLine(c.req.valid("param").id);
		const items = await findJourneyAlerts({ ...c.req.valid("query"), lineId, networkId });
		return c.json({ items, at: Temporal.Now.instant() });
	})
	.get("/lines/:id/girouette", lineParams, createQueryValidator(getLineGirouetteQuerySchema), async (c) => {
		const { id: lineId, networkId } = await findLine(c.req.valid("param").id);
		const { direction, destination } = c.req.valid("query");
		const girouette = await findGirouette({ networkId, lineId, directionId: directionIdOf(direction), destination });
		return c.json({ girouette: girouette?.data });
	})
	.get("/lines/:id/online-vehicles", lineParams, async (c) => {
		const line = await findLine(c.req.valid("param").id);

		const journeysByVehicle = new Map(
			journeysOfLine(line.id).flatMap((journey) =>
				journey.vehicle?.id !== undefined ? [[journey.vehicle.id, journey] as const] : [],
			),
		);
		const vehicleIds = [...journeysByVehicle.keys()];
		const vehicleList =
			vehicleIds.length > 0
				? await database.select().from(vehiclesTable).where(inArray(vehiclesTable.id, vehicleIds))
				: [];
		const starts = await findActivityStarts(vehicleIds.map((vehicleId) => ({ vehicleId, lineId: line.id })));

		return c.json(
			vehicleList.map((vehicle) => ({
				...vehicle,
				activity: {
					status: "online",
					since: starts.get(vehicle.id),
					lineId: line.id,
					...markerOf(journeysByVehicle.get(vehicle.id)),
				},
			})),
		);
	})
	.get("/lines/:id/online-journeys", lineParams, createQueryValidator(getLineOnlineJourneysQuerySchema), async (c) => {
		const line = await findLine(c.req.valid("param").id);
		const { positionTypes } = c.req.valid("query");

		const journeys = journeysOfLine(line.id)
			.filter(
				(journey) => positionTypes === undefined || positionTypes.includes(getVehicleJourneyPositionType(journey)),
			)
			.map((journey) => {
				const calls = journey.calls ?? [];
				const monitoredCall = calls.length > 1 ? calls[0] : undefined;
				const lastCall = calls.at(-1);
				return {
					id: journey.id,
					number: journey.vehicle?.number,
					direction: journey.direction,
					monitoredStop: monitoredCall?.stopName,
					running: (calls[0]?.distanceTraveled ?? 0) > 0,
					atStop: journey.position.atStop,
					destination: journey.destination,
					departureTime: monitoredCall !== undefined ? effectiveTime(monitoredCall) : undefined,
					arrivalTime: lastCall !== undefined ? effectiveTime(lastCall) : undefined,
				};
			})
			.sort((a, b) => {
				if (a.number === undefined || b.number === undefined) {
					return (a.number === undefined ? 1 : 0) - (b.number === undefined ? 1 : 0);
				}
				return compareLineNumbers(a.number, b.number);
			});

		return c.json(journeys);
	})
	.get("/lines/:id/recent-destinations", lineParams, async (c) => {
		const line = await findLine(c.req.valid("param").id);
		return c.json(await findRecentLineDestinations(line.id));
	})
	.get("/lines/:id/path", lineParams, async (c) => {
		const line = await findLine(c.req.valid("param").id);
		const noPath = `No path was found for line '${line.id}'.`;
		if ((line.references ?? []).length === 0) return c.json({ error: noPath }, 404);
		return c.json(orNotFound(await findLinePath(line), noPath));
	})
	.get(
		"/lines/:id/vehicle-assignments",
		lineParams,
		createQueryValidator(getLineVehicleAssignmentsQuerySchema),
		async (c) => {
			const line = await findLine(c.req.valid("param").id);
			const { date } = c.req.valid("query");

			const assignments = await findLineVehicleAssignments(line.id, date);
			const journeysByVehicle = await findLineJourneysByVehicle(
				line.id,
				assignments.vehicles.map((vehicle) => vehicle.id),
				date,
			);

			return c.json({
				...assignments,
				vehicles: assignments.vehicles.map((vehicle) => ({
					...vehicle,
					journeys: journeysByVehicle.get(vehicle.id) ?? [],
				})),
			});
		},
	);
