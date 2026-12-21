import { Hono } from "hono";
import { z } from "zod";

import type { EditorEntity } from "../core/database/schema.js";
import { createJsonValidator } from "../utils/validator-helpers.js";
import { requireEditor, signInEditor, signOutEditor } from "./middlewares/editor-middleware.js";

const editorToJson = ({ id, username, role, lastSeenAt, manageableNetworks, createdAt }: EditorEntity) => ({
	id,
	username,
	role,
	lastSeenAt,
	allowedNetworks: manageableNetworks,
	createdAt,
});

export const editorRoutes = new Hono()
	.post("/editors/session", createJsonValidator(z.object({ token: z.string().min(1) })), async (c) => {
		return c.json(editorToJson(await signInEditor(c, c.req.valid("json").token)));
	})
	.delete("/editors/session", async (c) => {
		signOutEditor(c);
		return c.body(null, 204);
	})
	.get("/editors/@me", requireEditor, async (c) => c.json(editorToJson(c.get("editor"))));
