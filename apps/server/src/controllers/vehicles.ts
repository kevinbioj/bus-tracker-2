import { vehicleJourneyLineTypeZodEnum } from "@bus-tracker/contracts";
import { and, asc, desc, eq, ilike, isNotNull, isNull } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";

import { database } from "../core/database/database.js";
import {
	networksTable,
	operatorsTable,
	vehicleAirConditioningStatuses,
	vehicleArchiveReasons,
	vehiclesTable,
} from "../core/database/schema.js";
import { recordEdition } from "../core/services/edition-service.js";
import { findVehicleDay } from "../core/services/journey-activity-service.js";
import { findActiveMonths, findLatestServiceDate } from "../core/services/line-activity-service.js";
import {
	findVehicleActivities,
	findVehicleActivityTimeline,
	markerOf,
} from "../core/services/vehicle-activity-service.js";
import {
	findLastVehicleReport,
	recordVehicleReport,
	vehicleReportSchema,
} from "../core/services/vehicle-report-service.js";
import { journeyOfVehicle } from "../core/store/journey-store.js";
import { getClientIp } from "../utils/client-ip.js";
import { httpError, orNotFound } from "../utils/http-errors.js";
import {
	createJsonValidator,
	createParamValidator,
	createQueryValidator,
	idSchema,
	jsonIdSchema,
} from "../utils/validator-helpers.js";
import { assertCanManageNetwork, requireEditor } from "./middlewares/editor-middleware.js";

const currentMonth = () => Temporal.Now.plainDateISO().toPlainYearMonth();

const searchVehiclesSchema = z.object({
	limit: z.coerce
		.number()
		.int("Limit must be an integer")
		.min(10, "Limit must be within [10; 10000]")
		.max(10000, "Limit must be within [10; 10000]")
		.default(10000),
	page: z.coerce
		.number()
		.int("Page must be an integer")
		.min(0, "Page must be a positive integer")
		.max(1000, "Page must be at most 1000")
		.default(0),
	networkId: z.coerce
		.number()
		.int("Network id must be an integer")
		.min(0, "Network id must be a positive integer")
		.optional(),
	operatorId: z.coerce
		.number()
		.int("Operator id must be an integer")
		.min(0, "Operator id must be a positive integer")
		.optional(),
	number: z.string().optional(),
	designation: z.string().optional(),
	sortBy: z.enum(["number", "designation"]).default("number"),
	sortOrder: z.enum(["asc", "desc"]).default("asc"),
	archived: z
		.enum(["true", "false"])
		.transform((value) => value === "true")
		.optional(),
});

const vehicleParams = createParamValidator(z.object({ id: idSchema }));

const getVehicleActivitiesQuerySchema = z.object({
	month: z
		.string()
		.regex(/20\d\d-\d\d/, "Invalid month format (expected e.g. 2024-10)")
		.default(() => currentMonth().toString())
		.transform((value) => Temporal.PlainYearMonth.from(value))
		.refine(
			(yearMonth) => Temporal.PlainYearMonth.compare(yearMonth, currentMonth()) <= 0,
			"The selected month must be the same or before as the current month.",
		),
});

const getVehicleDayQuerySchema = z.object({
	date: z
		.string()
		.regex(/^\d{4}-\d{2}-\d{2}$/, "Invalid date format (expected e.g. 2024-10-31)")
		.transform((value) => Temporal.PlainDate.from(value))
		.optional(),
});

const updateVehicleBodySchema = z.object({
	number: z.string().min(1, "Expected 'number' to be non-empty."),
	designation: z.string().nullable(),
	tcId: z.number().int().min(1, "Expected 'tcId' to be a valid identifier.").max(2_147_483_647).nullable(),
	type: vehicleJourneyLineTypeZodEnum,
	operatorId: jsonIdSchema.nullable(),
	airConditioning: z.enum(vehicleAirConditioningStatuses).nullable(),
	usbPorts: z.boolean().nullable(),
});

const archiveVehicleBodySchema = z.object({
	reason: z.enum(vehicleArchiveReasons),
	wipeReference: z.boolean(),
	archivedAt: z
		.string()
		.datetime({ offset: true })
		.optional()
		.transform((value) => (value ? Temporal.Instant.from(value) : Temporal.Now.instant())),
});

/** Libère la référence d'un véhicule archivé : un véhicule publié sous cette référence en devient un nouveau. */
const ARCHIVED_REF_SUFFIX = ":ARCHIVED";

const noVehicle = (id: number) => `No vehicle found with id '${id}'.`;

async function findVehicle(id: number) {
	const [vehicle] = await database.select().from(vehiclesTable).where(eq(vehiclesTable.id, id));
	return orNotFound(vehicle, noVehicle(id));
}

async function findEditableVehicle(id: number, editor: Parameters<typeof assertCanManageNetwork>[0]) {
	const vehicle = await findVehicle(id);
	assertCanManageNetwork(editor, vehicle.networkId, "Your privileges do not allow you to edit this vehicle");
	return vehicle;
}

export const vehicleRoutes = new Hono()
	.get("/vehicles", createQueryValidator(searchVehiclesSchema), async (c) => {
		const { limit, page, networkId, operatorId, number, designation, sortBy, sortOrder, archived } =
			c.req.valid("query");

		const vehicleList = await database
			.select()
			.from(vehiclesTable)
			.where(
				and(
					networkId ? eq(vehiclesTable.networkId, networkId) : undefined,
					operatorId ? eq(vehiclesTable.operatorId, operatorId) : undefined,
					number ? ilike(vehiclesTable.number, `%${number}%`) : undefined,
					designation ? ilike(vehiclesTable.designation, `%${designation}%`) : undefined,
					archived === undefined
						? undefined
						: archived
							? isNotNull(vehiclesTable.archivedAt)
							: isNull(vehiclesTable.archivedAt),
				),
			)
			.orderBy(sortOrder === "asc" ? asc(vehiclesTable[sortBy]) : desc(vehiclesTable[sortBy]), vehiclesTable.operatorId)
			.offset(page * limit)
			.limit(limit);

		const activities = await findVehicleActivities(vehicleList);
		return c.json(
			vehicleList.map(({ lastSeenAt, ...vehicle }) => ({ ...vehicle, activity: activities.get(vehicle.id) })),
		);
	})
	.get("/vehicles/:id", vehicleParams, async (c) => {
		const { id } = c.req.valid("param");

		const [data] = await database
			.select()
			.from(vehiclesTable)
			.innerJoin(networksTable, eq(networksTable.id, vehiclesTable.networkId))
			.leftJoin(operatorsTable, eq(operatorsTable.id, vehiclesTable.operatorId))
			.where(eq(vehiclesTable.id, id));
		const { vehicle, network, operator } = orNotFound(data, noVehicle(id));

		const [activities, activeMonths] = await Promise.all([
			findVehicleActivities([vehicle]),
			findActiveMonths({ vehicleId: vehicle.id }),
		]);
		const activity = activities.get(vehicle.id)!;

		return c.json({
			...vehicle,
			operator,
			activity: {
				...activity,
				since: activity.since?.toZonedDateTimeISO(network.timezone) ?? null,
				...markerOf(journeyOfVehicle(vehicle.id)),
			},
			activeMonths,
		});
	})
	.get("/vehicles/:id/activities", vehicleParams, createQueryValidator(getVehicleActivitiesQuerySchema), async (c) => {
		const { id } = c.req.valid("param");
		const { month } = c.req.valid("query");

		const [data] = await database
			.select({ timezone: networksTable.timezone })
			.from(vehiclesTable)
			.innerJoin(networksTable, eq(networksTable.id, vehiclesTable.networkId))
			.where(eq(vehiclesTable.id, id));
		const { timezone } = orNotFound(data, noVehicle(id));

		return c.json({ timeline: await findVehicleActivityTimeline(id, month, timezone) });
	})
	.get("/vehicles/:id/day", vehicleParams, createQueryValidator(getVehicleDayQuerySchema), async (c) => {
		const { id } = c.req.valid("param");
		const { date } = c.req.valid("query");

		const vehicle = await findVehicle(id);
		const latestServiceDate = date === undefined ? await findLatestServiceDate({ vehicleId: vehicle.id }) : undefined;
		const day =
			date ??
			(latestServiceDate !== undefined ? Temporal.PlainDate.from(latestServiceDate) : Temporal.Now.plainDateISO());

		return c.json({ date: day.toString(), ...(await findVehicleDay(vehicle.id, day)) });
	})
	.get("/vehicles/:id/reports/last", vehicleParams, async (c) => {
		return c.json((await findLastVehicleReport(c.req.valid("param").id)) ?? null);
	})
	.post("/vehicles/:id/reports", vehicleParams, createJsonValidator(vehicleReportSchema), async (c) => {
		const vehicle = await findVehicle(c.req.valid("param").id);
		const result = await recordVehicleReport(vehicle, c.req.valid("json"), getClientIp(c));
		switch (result.status) {
			case "disabled":
				throw httpError(403, "Air conditioning reports are currently disabled.");
			case "ineligible":
				throw httpError(400, "This vehicle is not eligible for air conditioning reports.");
			case "duplicate":
				return c.json(result, 409);
			default:
				return c.json(result);
		}
	})
	.put("/vehicles/:id", requireEditor, vehicleParams, createJsonValidator(updateVehicleBodySchema), async (c) => {
		const editor = c.get("editor");
		const vehicle = await findEditableVehicle(c.req.valid("param").id, editor);
		const data = c.req.valid("json");

		const updatedFields = (Object.keys(updateVehicleBodySchema.shape) as (keyof typeof data)[])
			.filter((field) => vehicle[field] !== data[field])
			.map((field) => ({ field, oldValue: vehicle[field], newValue: data[field] }));

		await database.update(vehiclesTable).set(data).where(eq(vehiclesTable.id, vehicle.id));
		await recordEdition(editor.id, { networkId: vehicle.networkId, vehicleId: vehicle.id }, updatedFields);
		return c.body(null, 204);
	})
	.post(
		"/vehicles/:id/archive",
		requireEditor,
		vehicleParams,
		createJsonValidator(archiveVehicleBodySchema),
		async (c) => {
			const editor = c.get("editor");
			const vehicle = await findEditableVehicle(c.req.valid("param").id, editor);
			const { reason, wipeReference, archivedAt } = c.req.valid("json");
			if (vehicle.archivedAt !== null) throw httpError(400, "This vehicle has already been archived");

			const ref = wipeReference ? `${vehicle.ref}${ARCHIVED_REF_SUFFIX}` : vehicle.ref;
			await database
				.update(vehiclesTable)
				.set({ archivedAt, archivedFor: reason, ref })
				.where(eq(vehiclesTable.id, vehicle.id));
			await recordEdition(editor.id, { networkId: vehicle.networkId, vehicleId: vehicle.id }, [
				{ type: "archivedAt", oldValue: null, newValue: archivedAt },
				{ type: "archivedFor", oldValue: null, newValue: reason },
				...(wipeReference ? [{ type: "ref", oldValue: vehicle.ref, newValue: ref }] : []),
			]);
			return c.body(null, 204);
		},
	)
	.post("/vehicles/:id/unarchive", requireEditor, vehicleParams, async (c) => {
		const editor = c.get("editor");
		const vehicle = await findEditableVehicle(c.req.valid("param").id, editor);
		if (vehicle.archivedAt === null) throw httpError(400, "This vehicle is not archived");
		if (vehicle.ref.endsWith(ARCHIVED_REF_SUFFIX)) {
			throw httpError(400, `Cannot unarchive a vehicle whose reference ends with ${ARCHIVED_REF_SUFFIX}`);
		}

		await database
			.update(vehiclesTable)
			.set({ archivedAt: null, archivedFor: null })
			.where(eq(vehiclesTable.id, vehicle.id));
		await recordEdition(editor.id, { networkId: vehicle.networkId, vehicleId: vehicle.id }, [
			{ type: "archivedAt", oldValue: vehicle.archivedAt, newValue: null },
			{ type: "archivedFor", oldValue: vehicle.archivedFor, newValue: null },
		]);
		return c.body(null, 204);
	});
