import { Hono } from "hono";
import * as z from "zod";

import {
	canPushLiveActivities,
	registerLiveActivity,
	unregisterLiveActivity,
} from "../core/services/live-activity-service.js";
import { httpError } from "../utils/http-errors.js";
import { createJsonValidator, createParamValidator } from "../utils/validator-helpers.js";

const tokenSchema = z
	.string()
	.regex(/^(?:[0-9a-f]{2}){16,256}$/i)
	.toLowerCase();

const registerSchema = z.object({ token: tokenSchema, journeyId: z.string().min(1).max(512) });

export const liveActivityRoutes = new Hono()
	.post("/live-activities", createJsonValidator(registerSchema), (c) => {
		if (!canPushLiveActivities) throw httpError(501, "Live activities are not configured on this server.");
		const { token, journeyId } = c.req.valid("json");
		if (!registerLiveActivity(token, journeyId)) throw httpError(503, "Too many live activities.");
		return c.body(null, 204);
	})
	.delete("/live-activities/:token", createParamValidator(z.object({ token: tokenSchema })), (c) => {
		unregisterLiveActivity(c.req.valid("param").token);
		return c.body(null, 204);
	});
