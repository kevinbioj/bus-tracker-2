import { sql } from "drizzle-orm";

import type { NetworkActivityLevel } from "../core/database/schema.js";
import { type DisposeableVehicleJourney, directionIdOf, serviceDateOf, tripIdOf } from "../core/journey.js";
import { isSmallint, toServiceMinute } from "../utils/service-minutes.js";
import { useCache } from "../utils/use-cache.js";
import { completeJourneyActivities, type JourneyActivityCompletion } from "./complete-journey-activities.js";
import { executeRegistration } from "./execute-registration.js";
import { importJourneyStops } from "./import/import-journey-stops.js";
import { activityStopKeys, toActivityCalls } from "./journey-activity-rows.js";

const LAST_WRITE_RETENTION_MS = 90 * 60_000;

const MAX_COMPLETIONS_PER_BATCH = 100;

type LastWrite = { tripId: string; headOrder: number | undefined; recordedMinute: number };

const lastWrites = useCache<LastWrite>(LAST_WRITE_RETENTION_MS);
const completedJourneys = useCache<string>(LAST_WRITE_RETENTION_MS);
const pendingCompletions = new Set<string>();

export function isJourneyActivityWriteDue(
	lastWrite: LastWrite | undefined,
	tripId: string,
	headOrder: number | undefined,
	recordedMinute: number,
) {
	return (
		lastWrite === undefined ||
		lastWrite.tripId !== tripId ||
		lastWrite.headOrder !== headOrder ||
		lastWrite.recordedMinute !== recordedMinute
	);
}

const journeyKeyOf = ({ serviceDate, tripId }: { serviceDate: string; tripId: string }) => `${serviceDate}|${tripId}`;
const completionKeyOf = (completion: JourneyActivityCompletion) =>
	`${completion.vehicleId}|${journeyKeyOf(completion)}`;

async function runCompletions(
	network: { id: number; activityLevel: Exclude<NetworkActivityLevel, "LINE"> },
	completions: JourneyActivityCompletion[],
) {
	for (const completion of completions) pendingCompletions.add(completionKeyOf(completion));
	try {
		for (const completion of await completeJourneyActivities(network, completions)) {
			completedJourneys.set(String(completion.vehicleId), journeyKeyOf(completion));
		}
	} catch (error) {
		console.error("✘ Failed to complete journey activities:", error);
	} finally {
		for (const completion of completions) pendingCompletions.delete(completionKeyOf(completion));
	}
}

export async function registerJourneyActivities(
	vehicleJourneys: DisposeableVehicleJourney[],
	network: { id: number; activityLevel: Exclude<NetworkActivityLevel, "LINE"> },
) {
	const withCalls = network.activityLevel === "JOURNEY_CALLS";

	const dueJourneys = vehicleJourneys.flatMap((journey) => {
		const vehicleId = journey.vehicle?.id;
		const { journeyRef, lineId } = journey;
		if (vehicleId === undefined || lineId === undefined || journeyRef === undefined) return [];

		const tripId = tripIdOf(journeyRef);
		const serviceDate = serviceDateOf(journey);
		const recordedMinute = toServiceMinute(serviceDate, journey.position.recordedAt);
		if (!isSmallint(recordedMinute)) return [];

		const headOrder = withCalls ? journey.calls?.[0]?.stopOrder : undefined;
		if (!isJourneyActivityWriteDue(lastWrites.get(String(vehicleId)), tripId, headOrder, recordedMinute)) return [];

		return [{ journey, vehicleId, lineId, tripId, serviceDate, write: { tripId, headOrder, recordedMinute } }];
	});

	if (dueJourneys.length === 0) return;

	const stopIdOf = await importJourneyStops(
		network.id,
		dueJourneys.flatMap(({ journey }) => activityStopKeys(journey.calls ?? [], withCalls)),
	);

	const inputs = dueJourneys.map(({ journey, vehicleId, lineId, tripId, serviceDate, write }) => ({
		vehicle_id: vehicleId,
		line_id: lineId,
		service_date: serviceDate,
		trip_id: tripId,
		direction_id: directionIdOf(journey.direction) ?? null,
		voiture_number: journey.voitureNumber ?? null,
		recorded_minute: write.recordedMinute,
		gps: journey.position.type === "GPS",
		...toActivityCalls(journey.calls ?? [], serviceDate, stopIdOf, withCalls),
	}));

	// Ordre stable des verrous : deux transactions concurrentes les prennent dans le même ordre.
	inputs.sort((a, b) => a.vehicle_id - b.vehicle_id || a.trip_id.localeCompare(b.trip_id));

	const registered = await executeRegistration(
		sql`SELECT register_journey_activities(${JSON.stringify(inputs)}::text::jsonb)`,
	);
	if (!registered) return;

	for (const { vehicleId, write } of dueJourneys) lastWrites.set(String(vehicleId), write);

	const completions: JourneyActivityCompletion[] = [];
	for (const { journey, vehicleId, serviceDate, tripId } of dueJourneys) {
		if (completions.length >= MAX_COMPLETIONS_PER_BATCH) break;
		const completion = { vehicleId, serviceDate, tripId, journeyRef: journey.journeyRef! };
		if (
			journey.isAdded ||
			completedJourneys.get(String(vehicleId)) === journeyKeyOf(completion) ||
			pendingCompletions.has(completionKeyOf(completion))
		)
			continue;
		completions.push(completion);
	}
	if (completions.length > 0) void runCompletions(network, completions);
}
