import { migrate } from "drizzle-orm/bun-sql/migrator";

import { database } from "./database.js";

export function migrateDatabase() {
	return migrate(database, {
		migrationsFolder: "./drizzle",
	});
}
