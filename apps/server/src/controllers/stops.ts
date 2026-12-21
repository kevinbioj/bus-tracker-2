import { Hono } from "hono";
import * as z from "zod";

import { buildNearbyDepartures } from "../core/services/nearby-departures-service.js";
import { buildStopAlerts, buildStopDepartures } from "../core/services/stop-board-service.js";
import { findStopMarkers } from "../core/services/stop-markers-service.js";
import { orNotFound } from "../utils/http-errors.js";
import {
	BOUNDS_ERROR,
	boundsQueryShape,
	createParamValidator,
	createQueryValidator,
	idListSchema,
	isOrderedBounds,
	MAX_LINE_IDS,
	MAX_NETWORK_IDS,
} from "../utils/validator-helpers.js";

const getStopMarkersQuery = z
	.object({
		...boundsQueryShape,
		networkId: idListSchema(MAX_NETWORK_IDS),
		// Lignes filtrées sur la carte : seules les stations qu'elles desservent.
		lineId: idListSchema(MAX_LINE_IDS),
		// Les quais ne servent qu'aux zooms les plus forts : inutile de les transporter en deçà.
		withStopPoints: z
			.enum(["true", "false"])
			.default("false")
			.transform((value) => value === "true"),
	})
	.refine(isOrderedBounds, BOUNDS_ERROR);

const getNearbyDeparturesQuery = z.object({
	latitude: z.coerce.number().min(-90).max(90),
	longitude: z.coerce.number().min(-180).max(180),
});

const getStopParams = z.object({ ref: z.string() });

const getStopDeparturesQuery = z.object({
	direction: z.enum(["departures", "arrivals"]).default("departures"),
	// Lignes filtrées sur la carte : le tableau ne présente qu'elles.
	lineId: idListSchema(MAX_LINE_IDS),
});

export const stopRoutes = new Hono()
	.get("/stops/markers", createQueryValidator(getStopMarkersQuery), async (c) => {
		const { networkId, lineId, ...filter } = c.req.valid("query");
		const items = await findStopMarkers({ ...filter, networkIds: networkId, lineIds: lineId });
		return c.json({ items, at: Temporal.Now.instant() });
	})
	.get("/stops/nearby", createQueryValidator(getNearbyDeparturesQuery), async (c) => {
		return c.json(await buildNearbyDepartures(c.req.valid("query")));
	})
	.get(
		"/stops/:ref/departures",
		createParamValidator(getStopParams),
		createQueryValidator(getStopDeparturesQuery),
		async (c) => {
			const { ref } = c.req.valid("param");
			const { direction, lineId } = c.req.valid("query");

			const result = await buildStopDepartures(ref, direction, lineId);
			if ("error" in result) return c.json({ error: result.error }, result.status);
			return c.json(result.payload);
		},
	)
	.get("/stops/:ref/alerts", createParamValidator(getStopParams), async (c) => {
		const { ref } = c.req.valid("param");
		const items = orNotFound(await buildStopAlerts(ref), `No stop area was found for ref "${ref}".`);
		return c.json({ items, at: Temporal.Now.instant() });
	});
