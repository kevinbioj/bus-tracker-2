import { isRefOf } from "@bus-tracker/contracts";
import { Hono } from "hono";
import * as z from "zod";

import { findScheduledJourney } from "../core/services/journey-calls-service.js";
import { buildNearbyDepartures } from "../core/services/nearby-departures-service.js";
import { resolveStop } from "../core/services/stop-area-service.js";
import { buildStopAlerts, buildStopDepartures } from "../core/services/stop-board-service.js";
import { findStopEquipments } from "../core/services/stop-equipment-service.js";
import { findStopMarkers } from "../core/services/stop-markers-service.js";
import {
	describePlatforms,
	describeStops,
	MIN_STOP_QUERY_LENGTH,
	searchStops,
} from "../core/services/stop-results-service.js";
import { httpError, orNotFound } from "../utils/http-errors.js";
import {
	BOUNDS_ERROR,
	boundsQueryShape,
	createParamValidator,
	createQueryValidator,
	idListSchema,
	isOrderedBounds,
	journeyDateQueryShape,
	MAX_LINE_IDS,
	MAX_NETWORK_IDS,
} from "../utils/validator-helpers.js";

const MAX_STOP_REFS = 100;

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

const stopRefSchema = z
	.string()
	.refine((ref) => isRefOf(ref, "StopArea") || isRefOf(ref, "StopPoint"), { message: "Not a stop ref." });

const getStopsQuery = z.object({
	ref: z
		.union([stopRefSchema, z.array(stopRefSchema).max(MAX_STOP_REFS)])
		.transform((refs) => (typeof refs === "string" ? [refs] : refs)),
});

const searchStopsQuery = z
	.object({
		query: z.string().trim().min(MIN_STOP_QUERY_LENGTH).max(100),
		// Pays affichés sur la carte, séparés par des virgules. Absent : tous.
		countryCodes: z
			.string()
			.optional()
			.transform((value) => value?.split(",")),
		// Lieu autour duquel chercher d'abord. Absent : aucune préférence.
		latitude: z.coerce.number().min(-90).max(90).optional(),
		longitude: z.coerce.number().min(-180).max(180).optional(),
	})
	.refine(({ latitude, longitude }) => (latitude === undefined) === (longitude === undefined), {
		message: "Latitude and longitude must be given together.",
	});

const getStopParams = z.object({ ref: z.string() });

const getStopDeparturesQuery = z.object({
	direction: z.enum(["departures", "arrivals"]).default("departures"),
	// Lignes filtrées sur la carte : le tableau ne présente qu'elles.
	lineId: idListSchema(MAX_LINE_IDS),
});

const getJourneyCallsQuery = z.object(journeyDateQueryShape);

export const stopRoutes = new Hono()
	.get("/stops", createQueryValidator(getStopsQuery), async (c) => {
		return c.json({ items: await describeStops(c.req.valid("query").ref) });
	})
	.get("/stops/markers", createQueryValidator(getStopMarkersQuery), async (c) => {
		const { networkId, lineId, ...filter } = c.req.valid("query");
		const items = await findStopMarkers({ ...filter, networkIds: networkId, lineIds: lineId });
		return c.json({ items, at: Temporal.Now.instant() });
	})
	.get("/stops/nearby", createQueryValidator(getNearbyDeparturesQuery), async (c) => {
		return c.json(await buildNearbyDepartures(c.req.valid("query")));
	})
	.get("/stops/search", createQueryValidator(searchStopsQuery), async (c) => {
		const { query, countryCodes, latitude, longitude } = c.req.valid("query");
		const near = latitude !== undefined && longitude !== undefined ? { latitude, longitude } : undefined;
		const items = await searchStops({ query, countryCodes, near });
		if (items === undefined) throw httpError(503, "Stop search is temporarily unavailable.");
		return c.json({ items });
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
	/**
	 * Desserte entière d'une course de la station, désignée par ses `journeyRef` et `serviceDate` : l'horaire
	 * théorique, et l'heure réelle de chaque arrêt quand le provider la connaît. La station dit lequel interroger.
	 */
	.get(
		"/stops/:ref/journey-calls",
		createParamValidator(getStopParams),
		createQueryValidator(getJourneyCallsQuery),
		async (c) => {
			const { ref } = c.req.valid("param");
			const journey = c.req.valid("query");

			const { stopArea } = orNotFound(await resolveStop(ref), `No stop area was found for ref "${ref}".`);
			const { calls, fares } = orNotFound(
				(await findScheduledJourney(stopArea.providerId, journey)) ?? undefined,
				`No journey was found with ref "${journey.journeyRef}".`,
			);
			return c.json({
				calls,
				fares,
				at: Temporal.Now.instant(),
			});
		},
	)
	.get("/stops/:ref/platforms", createParamValidator(getStopParams), async (c) => {
		const { ref } = c.req.valid("param");
		return c.json({ items: orNotFound(await describePlatforms(ref), `No stop area was found for ref "${ref}".`) });
	})
	.get("/stops/:ref/alerts", createParamValidator(getStopParams), async (c) => {
		const { ref } = c.req.valid("param");
		const items = orNotFound(await buildStopAlerts(ref), `No stop area was found for ref "${ref}".`);
		return c.json({ items, at: Temporal.Now.instant() });
	})
	.get("/stops/:ref/equipments", createParamValidator(getStopParams), async (c) => {
		const { ref } = c.req.valid("param");
		const items = orNotFound(await findStopEquipments(ref), `No stop area was found for ref "${ref}".`);
		return c.json({ items, at: Temporal.Now.instant() });
	});
