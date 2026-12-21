import { sql } from "drizzle-orm";

import { type DisposeableVehicleJourney, serviceDateOf } from "../core/journey.js";
import { useCache } from "../utils/use-cache.js";
import { executeRegistration } from "./execute-registration.js";

const ACTIVITY_THRESHOLD_MNS = 90;

/**
 * Délai en deçà duquel une activité déjà enregistrée sur la même ligne n'est pas réécrite. Les
 * courses arrivent à chaque cycle des providers, soit toutes les dix secondes pour certains : écrire
 * à chacune ferait de `line_activity` et `vehicle` les tables les plus réécrites de la base, pour une
 * précision dont l'application n'a pas l'usage — un véhicule n'y est hors ligne qu'après 10 min.
 */
const ACTIVITY_WRITE_INTERVAL_MS = 60_000;

type LastWrite = { lineId: number; recordedAtMs: number };

const lastWrites = useCache<LastWrite>(ACTIVITY_THRESHOLD_MNS * 60_000);

const isActivityWriteDue = (lastWrite: LastWrite | undefined, lineId: number, recordedAtMs: number) =>
	lastWrite === undefined ||
	lastWrite.lineId !== lineId ||
	recordedAtMs - lastWrite.recordedAtMs >= ACTIVITY_WRITE_INTERVAL_MS;

export async function registerActivities(vehicleJourneys: DisposeableVehicleJourney[]) {
	const writes = new Map<number, LastWrite>();
	const activities = vehicleJourneys.flatMap((vehicleJourney) => {
		const vehicleId = vehicleJourney.vehicle?.id;
		const { lineId } = vehicleJourney;
		if (lineId === undefined || vehicleId === undefined) return [];

		// Le fuseau de la position est ramené à UTC : les colonnes `timestamp` ignorent le décalage.
		const recordedAt = Temporal.Instant.from(vehicleJourney.position.recordedAt);
		if (!isActivityWriteDue(lastWrites.get(String(vehicleId)), lineId, recordedAt.epochMilliseconds)) return [];

		writes.set(vehicleId, { lineId, recordedAtMs: recordedAt.epochMilliseconds });
		return [
			{
				vehicle_id: vehicleId,
				line_id: lineId,
				recorded_at: recordedAt.toString(),
				service_date: serviceDateOf(vehicleJourney),
			},
		];
	});

	if (activities.length === 0) return;

	// Ordre stable des verrous de ligne : deux transactions concurrentes les prennent dans le même ordre.
	activities.sort((a, b) => a.vehicle_id - b.vehicle_id);

	const registered = await executeRegistration(
		sql`SELECT register_activities(${JSON.stringify(activities)}::text::jsonb, ${ACTIVITY_THRESHOLD_MNS}::integer)`,
	);
	if (registered) {
		for (const [vehicleId, write] of writes) lastWrites.set(String(vehicleId), write);
	}
}
