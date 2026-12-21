import { randomBytes } from "node:crypto";
import { and, asc, eq, inArray } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";

import { database } from "../../core/database/database.js";
import { type EditorEntity, editorsTable, networksTable } from "../../core/database/schema.js";
import {
	bulkDeleteSchema,
	createJsonValidator,
	createParamValidator,
	idSchema,
	jsonIdSchema,
} from "../../utils/validator-helpers.js";
import type { EditorVariables } from "../middlewares/editor-middleware.js";

const editorIdParamSchema = z.object({ id: idSchema });

const editorInputSchema = z.object({
	username: z.string().trim().min(1).max(64),
	discordId: z.string().trim().min(1).max(32).nullable(),
	enabled: z.boolean(),
	networkIds: z.array(jsonIdSchema).max(1000),
});

const generateToken = () => randomBytes(24).toString("base64url");

const isManagedEditor = eq(editorsTable.role, "EDITOR");

const byManagedEditorId = (id: number) => and(eq(editorsTable.id, id), isManagedEditor);

const notFound = (id: number) => ({ error: `No editor found with id '${id}'.` });

function adminEditorToJson({
	id,
	username,
	discordId,
	enabled,
	role,
	manageableNetworks,
	lastSeenAt,
	createdAt,
}: EditorEntity) {
	return {
		id,
		username,
		discordId,
		enabled: enabled ?? false,
		role,
		allowedNetworks: manageableNetworks,
		lastSeenAt,
		createdAt,
	};
}

async function findUnknownNetworkIds(networkIds: number[]) {
	if (networkIds.length === 0) return [];
	const known = await database
		.select({ id: networksTable.id })
		.from(networksTable)
		.where(inArray(networksTable.id, networkIds));
	const knownIds = new Set(known.map(({ id }) => id));
	return networkIds.filter((id) => !knownIds.has(id));
}

export const editorAdminRoutes = new Hono<EditorVariables>()
	.get("/editors", async (c) => {
		const editorList = await database
			.select()
			.from(editorsTable)
			.where(isManagedEditor)
			.orderBy(asc(editorsTable.username));
		return c.json(editorList.map(adminEditorToJson));
	})
	.get("/editors/:id", createParamValidator(editorIdParamSchema), async (c) => {
		const { id } = c.req.valid("param");
		const [editor] = await database.select().from(editorsTable).where(byManagedEditorId(id));
		if (editor === undefined) return c.json(notFound(id), 404);
		return c.json(adminEditorToJson(editor));
	})
	.post("/editors", createJsonValidator(editorInputSchema), async (c) => {
		const { networkIds, ...input } = c.req.valid("json");
		const uniqueNetworkIds = [...new Set(networkIds)];

		const unknownNetworkIds = await findUnknownNetworkIds(uniqueNetworkIds);
		if (unknownNetworkIds.length > 0) return c.json({ error: "Unknown networks.", networkIds: unknownNetworkIds }, 400);

		const token = generateToken();
		const [editor] = await database
			.insert(editorsTable)
			.values({ ...input, role: "EDITOR", token, manageableNetworks: uniqueNetworkIds })
			.returning();
		return c.json({ editor: adminEditorToJson(editor!), token }, 201);
	})
	.patch(
		"/editors/:id",
		createParamValidator(editorIdParamSchema),
		createJsonValidator(editorInputSchema.partial()),
		async (c) => {
			const { id } = c.req.valid("param");
			const { networkIds, ...input } = c.req.valid("json");

			const changes: Partial<EditorEntity> = { ...input };
			if (networkIds !== undefined) {
				const uniqueNetworkIds = [...new Set(networkIds)];
				const unknownNetworkIds = await findUnknownNetworkIds(uniqueNetworkIds);
				if (unknownNetworkIds.length > 0) {
					return c.json({ error: "Unknown networks.", networkIds: unknownNetworkIds }, 400);
				}
				changes.manageableNetworks = uniqueNetworkIds;
			}

			const [editor] =
				Object.keys(changes).length === 0
					? await database.select().from(editorsTable).where(byManagedEditorId(id))
					: await database.update(editorsTable).set(changes).where(byManagedEditorId(id)).returning();
			if (editor === undefined) return c.json(notFound(id), 404);
			return c.json(adminEditorToJson(editor));
		},
	)
	.post("/editors/:id/token", createParamValidator(editorIdParamSchema), async (c) => {
		const { id } = c.req.valid("param");
		const token = generateToken();
		const [editor] = await database.update(editorsTable).set({ token }).where(byManagedEditorId(id)).returning();
		if (editor === undefined) return c.json(notFound(id), 404);
		return c.json({ editor: adminEditorToJson(editor), token });
	})
	.delete("/editors/:id", createParamValidator(editorIdParamSchema), async (c) => {
		const { id } = c.req.valid("param");
		const [deleted] = await database
			.delete(editorsTable)
			.where(byManagedEditorId(id))
			.returning({ id: editorsTable.id });
		if (deleted === undefined) return c.json(notFound(id), 404);
		return c.body(null, 204);
	})
	.delete("/editors", createJsonValidator(bulkDeleteSchema), async (c) => {
		const { ids } = c.req.valid("json");
		const deleted = await database
			.delete(editorsTable)
			.where(and(inArray(editorsTable.id, ids), isManagedEditor))
			.returning({ id: editorsTable.id });
		return c.json({ ids: deleted.map(({ id }) => id) });
	});
