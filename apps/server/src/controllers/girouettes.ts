import { eq } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";

import { database } from "../core/database/database.js";
import { type EditorEntity, girouettesTable, linesTable } from "../core/database/schema.js";
import { recordEdition } from "../core/services/edition-service.js";
import { orNotFound } from "../utils/http-errors.js";
import { createJsonValidator, createParamValidator, idSchema } from "../utils/validator-helpers.js";
import { assertCanManageNetwork, requireEditor } from "./middlewares/editor-middleware.js";

/** Une girouette embarque ses images : son corps dépasse de loin la limite des autres requêtes. */
const MAX_GIROUETTE_BODY_BYTES = 1024 * 1024;

const lineIdParams = createParamValidator(z.object({ lineId: idSchema }));
const girouetteIdParams = createParamValidator(z.object({ id: idSchema }));

const girouetteInputSchema = z.object({
	directionId: z.number().int().min(0).max(1).nullable(),
	destinations: z.array(z.string()),
	data: z.record(z.string(), z.unknown()),
	enabled: z.boolean().default(true),
});

const girouetteInput = createJsonValidator(girouetteInputSchema, MAX_GIROUETTE_BODY_BYTES);

async function findManageableLine(lineId: number, editor: EditorEntity) {
	const [row] = await database.select().from(linesTable).where(eq(linesTable.id, lineId));
	const line = orNotFound(row, `No line found with id '${lineId}'.`);
	assertCanManageNetwork(editor, line.networkId, "Your privileges do not allow you to manage this line.");
	return line;
}

async function findManageableGirouette(id: number, editor: EditorEntity) {
	const [row] = await database.select().from(girouettesTable).where(eq(girouettesTable.id, id));
	const girouette = orNotFound(row, `No girouette found with id '${id}'.`);
	assertCanManageNetwork(editor, girouette.networkId, "Your privileges do not allow you to manage this girouette.");
	return girouette;
}

const recordGirouetteEdition = (
	editor: EditorEntity,
	girouette: { networkId: number; lineId: number | null },
	change: Record<string, unknown>,
) => recordEdition(editor.id, { networkId: girouette.networkId, lineId: girouette.lineId }, [change]);

export const girouetteRoutes = new Hono()
	.get("/lines/:lineId/girouettes", requireEditor, lineIdParams, async (c) => {
		const line = await findManageableLine(c.req.valid("param").lineId, c.get("editor"));
		return c.json(await database.select().from(girouettesTable).where(eq(girouettesTable.lineId, line.id)));
	})
	.post("/lines/:lineId/girouettes", requireEditor, lineIdParams, girouetteInput, async (c) => {
		const editor = c.get("editor");
		const line = await findManageableLine(c.req.valid("param").lineId, editor);

		const [created] = await database
			.insert(girouettesTable)
			.values({ ...c.req.valid("json"), networkId: line.networkId, lineId: line.id })
			.returning();
		await recordGirouetteEdition(editor, created!, { action: "create_girouette", girouetteId: created!.id });
		return c.json(created, 201);
	})
	.put("/girouettes/:id", requireEditor, girouetteIdParams, girouetteInput, async (c) => {
		const editor = c.get("editor");
		const girouette = await findManageableGirouette(c.req.valid("param").id, editor);
		const { directionId, destinations, data, enabled } = c.req.valid("json");

		const [updated] = await database
			.update(girouettesTable)
			.set({ directionId, destinations, data, enabled })
			.where(eq(girouettesTable.id, girouette.id))
			.returning();
		await recordGirouetteEdition(editor, girouette, { action: "update_girouette", girouetteId: girouette.id });
		return c.json(updated);
	})
	.patch(
		"/girouettes/:id/enabled",
		requireEditor,
		girouetteIdParams,
		createJsonValidator(z.object({ enabled: z.boolean() })),
		async (c) => {
			const editor = c.get("editor");
			const girouette = await findManageableGirouette(c.req.valid("param").id, editor);
			const { enabled } = c.req.valid("json");

			const [updated] = await database
				.update(girouettesTable)
				.set({ enabled })
				.where(eq(girouettesTable.id, girouette.id))
				.returning();
			await recordGirouetteEdition(editor, girouette, {
				action: "toggle_girouette_enabled",
				girouetteId: girouette.id,
				enabled,
			});
			return c.json(updated);
		},
	)
	.delete("/girouettes/:id", requireEditor, girouetteIdParams, async (c) => {
		const editor = c.get("editor");
		const girouette = await findManageableGirouette(c.req.valid("param").id, editor);

		await database.delete(girouettesTable).where(eq(girouettesTable.id, girouette.id));
		await recordGirouetteEdition(editor, girouette, { action: "delete_girouette", girouetteId: girouette.id });
		return c.body(null, 204);
	});
