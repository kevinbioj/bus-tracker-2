import { eq } from "drizzle-orm";
import { Hono } from "hono";
import * as z from "zod";

import { database } from "../core/database/database.js";
import { linesTable, networksTable, operatorsTable } from "../core/database/schema.js";
import { compareLines } from "../core/lines.js";
import { journeysOfNetwork } from "../core/store/journey-store.js";
import { orNotFound } from "../utils/http-errors.js";
import { createParamValidator, createQueryValidator, idSchema } from "../utils/validator-helpers.js";

const getNetworkByIdQuerySchema = z.object({
	withDetails: z
		.enum(["true", "false"])
		.default("false")
		.transform((value) => value === "true"),
});

export const networkRoutes = new Hono()
	.get("/networks", async (c) => c.json(await database.select().from(networksTable)))
	.get(
		"/networks/:id",
		createParamValidator(z.object({ id: idSchema })),
		createQueryValidator(getNetworkByIdQuerySchema),
		async (c) => {
			const { id } = c.req.valid("param");
			const { withDetails } = c.req.valid("query");

			const network = orNotFound(
				(await database.select().from(networksTable).where(eq(networksTable.id, id))).at(0),
				`No network found with id '${id}'.`,
			);
			if (!withDetails) return c.json(network);

			const journeysByLineId = Map.groupBy(journeysOfNetwork(id), (journey) => journey.lineId);
			const [operatorList, lineList] = await Promise.all([
				database.select().from(operatorsTable).where(eq(operatorsTable.networkId, id)),
				database.select().from(linesTable).where(eq(linesTable.networkId, id)),
			]);

			return c.json({
				...network,
				operators: operatorList.map(({ networkId, ...operator }) => operator),
				lines: lineList.toSorted(compareLines).map(({ networkId, ...line }) => {
					const journeys = journeysByLineId.get(line.id) ?? [];
					return {
						...line,
						onlineMarkerCount: journeys.length,
						onlineVehicleCount: journeys.filter((journey) => journey.vehicle?.id !== undefined).length,
					};
				}),
			});
		},
	);
