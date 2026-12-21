import { Hono } from "hono";
import * as z from "zod";

import { findNetworkNotes } from "../core/services/network-note-service.js";
import { createParamValidator, idSchema } from "../utils/validator-helpers.js";

export const networkNoteRoutes = new Hono().get(
	"/networks/:id/notes",
	createParamValidator(z.object({ id: idSchema })),
	async (c) => {
		const notes = await findNetworkNotes(c.req.valid("param").id);
		return c.json(notes.map(({ id, title, content, updatedAt }) => ({ id, title, content, updatedAt })));
	},
);
