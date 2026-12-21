import { isPathRef, vehicleJourneyPositionTypes } from "@bus-tracker/contracts";
import { Hono } from "hono";
import * as z from "zod";

import { findJourneyAlerts } from "../core/services/service-alert-service.js";
import { buildJourneyDetails } from "../core/services/vehicle-journey-details.js";
import { findMarkers } from "../core/services/vehicle-journey-markers.js";
import { findJourneyPaths, findPath } from "../core/services/vehicle-journey-paths.js";
import { findShowcase } from "../core/services/vehicle-journey-showcase.js";
import { getJourney } from "../core/store/journey-store.js";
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

const commaSeparated = z
	.string()
	.optional()
	.transform((value) => value?.split(",").filter((item) => item.length > 0));

const getVehicleJourneyMarkersQuery = z
	.object({
		...boundsQueryShape,
		includeMarker: z.string().optional(),
		excludeScheduled: z.coerce.boolean().optional(),
		countryCodes: commaSeparated,
		positionTypes: commaSeparated.pipe(z.array(z.enum(vehicleJourneyPositionTypes)).optional()),
		networkId: idListSchema(MAX_NETWORK_IDS),
		lineId: idListSchema(MAX_LINE_IDS),
	})
	.refine(isOrderedBounds, BOUNDS_ERROR);

const getShowcaseQuery = z.object({
	latitude: z.coerce.number().min(-90).max(90).optional(),
	longitude: z.coerce.number().min(-180).max(180).optional(),
});

const getVehicleJourneyParams = z.object({ id: z.string() });

const getPathParams = z.object({
	ref: z.string().max(512).refine(isPathRef, { message: "Not a path reference." }),
});

const findTrackedJourney = (id: string) => orNotFound(getJourney(id), `No journey was found with id "${id}".`);

export const vehicleJourneyRoutes = new Hono()
	.get("/vehicle-journeys/markers", createQueryValidator(getVehicleJourneyMarkersQuery), async (c) => {
		const { lineId, networkId, ...filter } = c.req.valid("query");
		const items = await findMarkers({ ...filter, networkIds: networkId, lineIds: lineId });
		return c.json({ items, at: Temporal.Now.instant() });
	})
	.get("/vehicle-journeys/showcase", createQueryValidator(getShowcaseQuery), async (c) => {
		const { latitude, longitude } = c.req.valid("query");
		const showcase = orNotFound(
			await findShowcase(latitude !== undefined && longitude !== undefined ? { latitude, longitude } : undefined),
			"No showcase journey is available.",
		);

		const { journey, stop } = showcase;
		return c.json({
			id: journey.id,
			position: { latitude: journey.position.latitude, longitude: journey.position.longitude },
			stop,
		});
	})
	.get("/vehicle-journeys/:id", createParamValidator(getVehicleJourneyParams), async (c) => {
		return c.json(await buildJourneyDetails(findTrackedJourney(c.req.valid("param").id)));
	})
	.get("/vehicle-journeys/:id/alerts", createParamValidator(getVehicleJourneyParams), async (c) => {
		const journey = findTrackedJourney(c.req.valid("param").id);
		return c.json({ items: await findJourneyAlerts(journey), at: Temporal.Now.instant() });
	})
	/**
	 * Tracés d'une course en un seul appel : celui qu'elle suit, et les portions que sa déviation lui
	 * fait abandonner. `/paths/:ref` reste servie pour les clients qui ne connaissent que le premier.
	 */
	.get("/vehicle-journeys/:id/paths", createParamValidator(getVehicleJourneyParams), async (c) => {
		const { id } = c.req.valid("param");
		const journey = findTrackedJourney(id);
		orNotFound(journey.pathRef, `Journey "${id}" has no path.`);
		return c.json(orNotFound(await findJourneyPaths(journey), `No path was found for journey "${id}".`));
	})
	.get("/paths/:ref", createParamValidator(getPathParams), async (c) => {
		const { ref } = c.req.valid("param");
		return c.json(orNotFound(await findPath(ref), `No path was found with ref "${ref}".`));
	});
