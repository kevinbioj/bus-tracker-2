import { Hono } from "hono";
import { createMiddleware } from "hono/factory";

import { isAdmin } from "../../core/services/editor-permissions.js";
import { type EditorMiddlewareVariables, editorMiddleware } from "../middlewares/editor-middleware.js";

export const adminRouter = new Hono<EditorMiddlewareVariables<true>>();

adminRouter.use(
	editorMiddleware({ required: true }),
	createMiddleware<EditorMiddlewareVariables<true>>(async (c, next) => {
		if (!isAdmin(c.get("editor")))
			return c.json({ error: "Your privileges do not allow you to access this resource." }, 403);
		await next();
	}),
);
