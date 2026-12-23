import { Hono } from "hono";
import { createMiddleware } from "hono/factory";

import { isAdmin } from "../../core/services/editor-permissions.js";
import { httpError } from "../../utils/http-errors.js";
import { type EditorVariables, requireEditor } from "../middlewares/editor-middleware.js";
import { announcementAdminRoutes } from "./announcements.js";
import { dataSourceAdminRoutes } from "./data-sources.js";
import { editorAdminRoutes } from "./editors.js";
import { networkNoteAdminRoutes } from "./network-notes.js";

export const adminRoutes = new Hono<EditorVariables>()
	.use(
		requireEditor,
		createMiddleware<EditorVariables>(async (c, next) => {
			if (!isAdmin(c.get("editor"))) throw httpError(403, "Your privileges do not allow you to access this resource.");
			await next();
		}),
	)
	.route("/", announcementAdminRoutes)
	.route("/", dataSourceAdminRoutes)
	.route("/", editorAdminRoutes)
	.route("/", networkNoteAdminRoutes);
