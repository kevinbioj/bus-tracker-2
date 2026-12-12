import * as z from "zod";

import { findNetworkNotes } from "../core/services/network-note-service.js";
import { hono } from "../server.js";
import { createParamValidator, idSchema } from "../utils/validator-helpers.js";

const getNetworkNotesParamSchema = z.object({
	id: idSchema,
});

hono.get("/networks/:id/notes", createParamValidator(getNetworkNotesParamSchema), async (c) => {
	const { id } = c.req.valid("param");
	const notes = await findNetworkNotes(id);
	return c.json(notes.map(({ id, title, content, updatedAt }) => ({ id, title, content, updatedAt })));
});
