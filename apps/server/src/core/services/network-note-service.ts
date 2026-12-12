import { asc, eq } from "drizzle-orm";

import { database } from "../database/database.js";
import { networkNotesTable } from "../database/schema.js";

export function findNetworkNotes(networkId: number) {
	return database
		.select()
		.from(networkNotesTable)
		.where(eq(networkNotesTable.networkId, networkId))
		.orderBy(asc(networkNotesTable.sortOrder), asc(networkNotesTable.id));
}
