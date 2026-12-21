import { database } from "../database/database.js";
import { editionLogsTable } from "../database/schema.js";

type EditedEntity = { networkId: number; lineId?: number | null; vehicleId?: number };

/** Journalise une modification : `editorId` nul pour une modification issue de signalements. */
export async function recordEdition(editorId: number | null, entity: EditedEntity, updatedFields: unknown[]) {
	await database.insert(editionLogsTable).values({ editorId, ...entity, updatedFields });
}
