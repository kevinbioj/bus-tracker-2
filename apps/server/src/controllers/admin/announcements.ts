import { desc, eq, inArray, sql } from "drizzle-orm";
import { Hono } from "hono";
import { z } from "zod";

import { database } from "../../core/database/database.js";
import { type AnnouncementEntity, announcementsTable, announcementType } from "../../core/database/schema.js";
import {
	bulkDeleteSchema,
	createJsonValidator,
	createParamValidator,
	idSchema,
} from "../../utils/validator-helpers.js";
import type { EditorVariables } from "../middlewares/editor-middleware.js";

const announcementIdParamSchema = z.object({ id: idSchema });

const instantSchema = z.iso
	.datetime({ offset: true })
	.transform((value) => Temporal.Instant.from(value))
	.nullable();

const announcementInputSchema = z.object({
	title: z.string().trim().min(1).max(256),
	content: z.string().trim().min(1).nullable(),
	type: z.enum(announcementType),
	publishedAt: instantSchema,
	expiresAt: instantSchema,
});

const isValidSchedule = ({ publishedAt, expiresAt }: Pick<AnnouncementEntity, "publishedAt" | "expiresAt">) =>
	publishedAt === null || expiresAt === null || Temporal.Instant.compare(expiresAt, publishedAt) > 0;

const invalidSchedule = { error: "An announcement must expire after it is published." };

const notFound = (id: number) => ({ error: `No announcement found with id '${id}'.` });

export const announcementAdminRoutes = new Hono<EditorVariables>()
	.get("/announcements", async (c) => {
		const announcementList = await database
			.select()
			.from(announcementsTable)
			.orderBy(sql`${announcementsTable.publishedAt} desc nulls first`, desc(announcementsTable.createdAt));
		return c.json(announcementList);
	})
	.get("/announcements/:id", createParamValidator(announcementIdParamSchema), async (c) => {
		const { id } = c.req.valid("param");
		const [announcement] = await database.select().from(announcementsTable).where(eq(announcementsTable.id, id));
		if (announcement === undefined) return c.json(notFound(id), 404);
		return c.json(announcement);
	})
	.post("/announcements", createJsonValidator(announcementInputSchema), async (c) => {
		const input = c.req.valid("json");
		if (!isValidSchedule(input)) return c.json(invalidSchedule, 400);

		const now = Temporal.Now.instant();
		const [announcement] = await database
			.insert(announcementsTable)
			.values({ ...input, createdAt: now, updatedAt: now })
			.returning();
		return c.json(announcement, 201);
	})
	.patch(
		"/announcements/:id",
		createParamValidator(announcementIdParamSchema),
		createJsonValidator(announcementInputSchema.partial()),
		async (c) => {
			const { id } = c.req.valid("param");
			const input = c.req.valid("json");

			const [existing] = await database.select().from(announcementsTable).where(eq(announcementsTable.id, id));
			if (existing === undefined) return c.json(notFound(id), 404);
			if (!isValidSchedule({ ...existing, ...input })) return c.json(invalidSchedule, 400);

			const [announcement] = await database
				.update(announcementsTable)
				.set({ ...input, updatedAt: Temporal.Now.instant() })
				.where(eq(announcementsTable.id, id))
				.returning();
			return c.json(announcement);
		},
	)
	.delete("/announcements/:id", createParamValidator(announcementIdParamSchema), async (c) => {
		const { id } = c.req.valid("param");
		const [deleted] = await database
			.delete(announcementsTable)
			.where(eq(announcementsTable.id, id))
			.returning({ id: announcementsTable.id });
		if (deleted === undefined) return c.json(notFound(id), 404);
		return c.body(null, 204);
	})
	.delete("/announcements", createJsonValidator(bulkDeleteSchema), async (c) => {
		const { ids } = c.req.valid("json");
		const deleted = await database
			.delete(announcementsTable)
			.where(inArray(announcementsTable.id, ids))
			.returning({ id: announcementsTable.id });
		return c.json({ ids: deleted.map(({ id }) => id) });
	});
