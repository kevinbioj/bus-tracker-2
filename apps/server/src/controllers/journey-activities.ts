import { Hono } from "hono";
import * as z from "zod";

import { findJourneyActivity } from "../core/services/journey-activity-service.js";
import { orNotFound } from "../utils/http-errors.js";
import { createParamValidator, idSchema } from "../utils/validator-helpers.js";

export const journeyActivityRoutes = new Hono().get(
	"/journey-activities/:id",
	createParamValidator(z.object({ id: idSchema })),
	async (c) => {
		const { id } = c.req.valid("param");
		return c.json(orNotFound(await findJourneyActivity(id), `No journey activity found with id '${id}'.`));
	},
);
