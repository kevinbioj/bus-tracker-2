import { and, eq, inArray, max } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";

import { database } from "../../core/database/database.js";
import { networkNotesTable, networksTable } from "../../core/database/schema.js";
import { findNetworkNotes } from "../../core/services/network-note-service.js";
import { createJsonValidator, createParamValidator, idSchema, jsonIdSchema } from "../../utils/validator-helpers.js";
import type { EditorVariables } from "../middlewares/editor-middleware.js";

const networkIdParamSchema = z.object({ networkId: idSchema });
const noteIdParamSchema = z.object({ id: idSchema });

const noteInputSchema = z.object({
	title: z.string().trim().min(1).max(256),
	content: z.string().trim().min(1).nullable(),
});

const noteOrderSchema = z.object({ noteIds: z.array(jsonIdSchema) });

const noteNotFound = (id: number) => ({ error: `No network note found with id '${id}'.` });
const networkNotFound = (id: number) => ({ error: `No network found with id '${id}'.` });

export const networkNoteAdminRoutes = new Hono<EditorVariables>()
	.get("/networks/:networkId/notes", createParamValidator(networkIdParamSchema), async (c) => {
		const { networkId } = c.req.valid("param");
		return c.json(await findNetworkNotes(networkId));
	})
	.post(
		"/networks/:networkId/notes",
		createParamValidator(networkIdParamSchema),
		createJsonValidator(noteInputSchema),
		async (c) => {
			const { networkId } = c.req.valid("param");
			const input = c.req.valid("json");

			const [network] = await database
				.select({ id: networksTable.id })
				.from(networksTable)
				.where(eq(networksTable.id, networkId));
			if (network === undefined) return c.json(networkNotFound(networkId), 404);

			const [last] = await database
				.select({ sortOrder: max(networkNotesTable.sortOrder) })
				.from(networkNotesTable)
				.where(eq(networkNotesTable.networkId, networkId));

			const now = Temporal.Now.instant();
			const [note] = await database
				.insert(networkNotesTable)
				.values({ ...input, networkId, sortOrder: (last?.sortOrder ?? -1) + 1, createdAt: now, updatedAt: now })
				.returning();
			return c.json(note, 201);
		},
	)
	.put(
		"/networks/:networkId/notes/order",
		createParamValidator(networkIdParamSchema),
		createJsonValidator(noteOrderSchema),
		async (c) => {
			const { networkId } = c.req.valid("param");
			const { noteIds } = c.req.valid("json");

			const notes = await database
				.select({ id: networkNotesTable.id })
				.from(networkNotesTable)
				.where(and(eq(networkNotesTable.networkId, networkId), inArray(networkNotesTable.id, noteIds)));
			if (notes.length !== noteIds.length) return c.json({ error: "Every note must belong to this network." }, 400);

			await database.transaction(async (tx) => {
				for (const [sortOrder, id] of noteIds.entries()) {
					await tx.update(networkNotesTable).set({ sortOrder }).where(eq(networkNotesTable.id, id));
				}
			});
			return c.json(await findNetworkNotes(networkId));
		},
	)
	.get("/network-notes/:id", createParamValidator(noteIdParamSchema), async (c) => {
		const { id } = c.req.valid("param");
		const [note] = await database.select().from(networkNotesTable).where(eq(networkNotesTable.id, id));
		if (note === undefined) return c.json(noteNotFound(id), 404);
		return c.json(note);
	})
	.patch(
		"/network-notes/:id",
		createParamValidator(noteIdParamSchema),
		createJsonValidator(noteInputSchema.partial()),
		async (c) => {
			const { id } = c.req.valid("param");
			const input = c.req.valid("json");

			const [note] = await database
				.update(networkNotesTable)
				.set({ ...input, updatedAt: Temporal.Now.instant() })
				.where(eq(networkNotesTable.id, id))
				.returning();
			if (note === undefined) return c.json(noteNotFound(id), 404);
			return c.json(note);
		},
	)
	.delete("/network-notes/:id", createParamValidator(noteIdParamSchema), async (c) => {
		const { id } = c.req.valid("param");
		const [deleted] = await database
			.delete(networkNotesTable)
			.where(eq(networkNotesTable.id, id))
			.returning({ id: networkNotesTable.id });
		if (deleted === undefined) return c.json(noteNotFound(id), 404);
		return c.body(null, 204);
	});
