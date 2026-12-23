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

const HELD_ACTIVITIES_FLUSH_INTERVAL_MS = 30_000;

type LastWrite = { lineId: number; recordedAtMs: number };

type ActivityInput = { vehicle_id: number; line_id: number; recorded_at: string; service_date: string };

type HeldActivity = { input: ActivityInput; recordedAtMs: number; heldAtMs: number };

const lastWrites = useCache<LastWrite>(ACTIVITY_THRESHOLD_MNS * 60_000);

/**
 * Dernière observation non écrite de chaque véhicule sur chaque ligne. Sans elle, la fin d'une activité
 * serait perdue dès qu'elle suit de moins d'une minute l'écriture précédente : une course arrivée à son
 * terminus n'est plus publiée, aucune observation ultérieure ne viendrait corriger l'heure enregistrée.
 */
const heldActivities = new Map<string, HeldActivity>();

const heldKeyOf = (input: ActivityInput) => `${input.vehicle_id}|${input.line_id}`;

const isActivityWriteDue = (lastWrite: LastWrite | undefined, lineId: number, recordedAtMs: number) =>
	lastWrite === undefined ||
	lastWrite.lineId !== lineId ||
	recordedAtMs - lastWrite.recordedAtMs >= ACTIVITY_WRITE_INTERVAL_MS;

function holdActivity(input: ActivityInput, recordedAtMs: number) {
	const key = heldKeyOf(input);
	const held = heldActivities.get(key);
	if (held !== undefined && held.recordedAtMs >= recordedAtMs) return;
	heldActivities.set(key, { input, recordedAtMs, heldAtMs: Date.now() });
}

function writeActivities(activities: ActivityInput[]) {
	// Ordre stable des verrous de ligne : deux transactions concurrentes les prennent dans le même ordre.
	activities.sort((a, b) => a.vehicle_id - b.vehicle_id || a.line_id - b.line_id);

	return executeRegistration(
		sql`SELECT register_activities(${JSON.stringify(activities)}::text::jsonb, ${ACTIVITY_THRESHOLD_MNS}::integer)`,
	);
}

export async function registerActivities(vehicleJourneys: DisposeableVehicleJourney[]) {
	const writes = new Map<number, LastWrite>();
	const activities = vehicleJourneys.flatMap((vehicleJourney) => {
		const vehicleId = vehicleJourney.vehicle?.id;
		const { lineId } = vehicleJourney;
		if (lineId === undefined || vehicleId === undefined) return [];

		// Le fuseau de la position est ramené à UTC : les colonnes `timestamp` ignorent le décalage.
		const recordedAt = Temporal.Instant.from(vehicleJourney.position.recordedAt);
		const recordedAtMs = recordedAt.epochMilliseconds;
		const input: ActivityInput = {
			vehicle_id: vehicleId,
			line_id: lineId,
			recorded_at: recordedAt.toString(),
			service_date: serviceDateOf(vehicleJourney),
		};

		const lastWrite = lastWrites.get(String(vehicleId));
		if (!isActivityWriteDue(lastWrite, lineId, recordedAtMs)) {
			if (lastWrite !== undefined && recordedAtMs > lastWrite.recordedAtMs) holdActivity(input, recordedAtMs);
			return [];
		}

		writes.set(vehicleId, { lineId, recordedAtMs });
		return [input];
	});

	if (activities.length === 0) return;

	const registered = await writeActivities(activities);
	if (!registered) return;

	for (const [vehicleId, write] of writes) {
		lastWrites.set(String(vehicleId), write);
		const heldKey = `${vehicleId}|${write.lineId}`;
		const held = heldActivities.get(heldKey);
		if (held !== undefined && held.recordedAtMs <= write.recordedAtMs) heldActivities.delete(heldKey);
	}
}

/**
 * Écrit les observations retenues qu'aucune autre n'a suivies. Un véhicule qui roule voit la sienne
 * remplacée ou écrite entre-temps : seules les fins d'activité et les arrêts prolongés arrivent ici.
 */
export async function flushHeldActivities() {
	const now = Date.now();
	const due = [...heldActivities].filter(([, held]) => now - held.heldAtMs >= ACTIVITY_WRITE_INTERVAL_MS);
	if (due.length === 0) return;

	const registered = await writeActivities(due.map(([, held]) => held.input));
	if (!registered) return;

	for (const [key, held] of due) {
		if (heldActivities.get(key) === held) heldActivities.delete(key);

		const { vehicle_id: vehicleId, line_id: lineId } = held.input;
		const lastWrite = lastWrites.get(String(vehicleId));
		if (lastWrite?.lineId === lineId && lastWrite.recordedAtMs < held.recordedAtMs) {
			lastWrites.set(String(vehicleId), { lineId, recordedAtMs: held.recordedAtMs });
		}
	}
}

// Minuterie plutôt que lot suivant : après la dernière course du soir, le réseau n'en envoie plus.
setInterval(() => void flushHeldActivities(), HELD_ACTIVITIES_FLUSH_INTERVAL_MS).unref();
