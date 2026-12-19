import * as z from "zod";

import { findJourneyActivity } from "../core/services/journey-activity-service.js";
import { hono } from "../server.js";
import { createParamValidator, idSchema } from "../utils/validator-helpers.js";

const getJourneyActivityParamSchema = z.object({
	id: idSchema,
});

hono.get("/journey-activities/:id", createParamValidator(getJourneyActivityParamSchema), async (c) => {
	const { id } = c.req.valid("param");

	const journeyActivity = await findJourneyActivity(id);
	if (journeyActivity === undefined) return c.json({ error: `No journey activity found with id '${id}'.` }, 404);

	return c.json(journeyActivity);
});
