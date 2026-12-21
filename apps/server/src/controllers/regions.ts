import { asc } from "drizzle-orm";
import { Hono } from "hono";

import { database } from "../core/database/database.js";
import { regionsTable } from "../core/database/schema.js";
import { localizedName } from "../core/regions.js";

export const regionRoutes = new Hono().get("/regions", async (c) => {
	const regionList = await database.select().from(regionsTable).orderBy(asc(regionsTable.sortOrder));
	return c.json(
		regionList.map(({ name, ...region }) => ({
			...region,
			// Gardé en chaîne simple pour les clients antérieurs aux noms traduits.
			name: localizedName(name),
			localizedNames: name,
		})),
	);
});
