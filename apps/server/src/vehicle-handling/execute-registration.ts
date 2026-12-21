import { SQL as BunSQL } from "bun";
import { DrizzleQueryError, type SQL } from "drizzle-orm";

import { database } from "../core/database/database.js";

export async function executeRegistration(query: SQL, retryCount = 3): Promise<boolean> {
	try {
		await database.execute(query);
		return true;
	} catch (error) {
		if (
			error instanceof DrizzleQueryError &&
			error.cause instanceof BunSQL.PostgresError &&
			error.cause.errno === "40P01"
		) {
			if (retryCount === 0) {
				return false;
			}

			return executeRegistration(query, retryCount - 1);
		}

		console.error(error);
		return false;
	}
}
