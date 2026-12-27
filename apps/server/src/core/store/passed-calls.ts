import type { VehicleJourneyCall } from "@bus-tracker/contracts";

import type { DisposeableVehicleJourney } from "../journey.js";

/** L'horaire théorique, que le client sait demander, ne dit rien d'autre de ces arrêts : inutile de les garder. */
const isScheduledOnly = (call: VehicleJourneyCall) =>
	call.expectedTime === undefined && call.callStatus === "SCHEDULED";

/** Les clients affichent l'heure telle qu'écrite : elle doit l'être dans le fuseau de l'arrêt, or un relevé peut l'être en UTC. */
function withOffsetOf(localTime: string, time: string) {
	const timeZone = /[+-]\d{2}:\d{2}$/.exec(localTime)?.[0] ?? "UTC";
	return Temporal.Instant.from(time).toString({ timeZone, smallestUnit: "second" });
}

/**
 * Arrêts desservis depuis que la course est suivie. Les providers ne publient que ceux à venir : l'heure d'un arrêt
 * passé est la dernière qui en était annoncée.
 */
export function passedCallsOf(
	known: DisposeableVehicleJourney | undefined,
	journey: DisposeableVehicleJourney,
): VehicleJourneyCall[] | undefined {
	// Un véhicule enchaîne les courses sous le même identifiant.
	if (
		known === undefined ||
		journey.journeyRef === undefined ||
		known.journeyRef !== journey.journeyRef ||
		known.serviceDate !== journey.serviceDate
	) {
		return undefined;
	}

	const nextOrder = journey.calls?.[0]?.stopOrder;
	if (nextOrder === undefined) return known.passedCalls;

	const now = Date.now();
	const newlyPassed = (known.calls ?? [])
		.filter((call) => call.stopOrder < nextOrder && (journey.isAdded || !isScheduledOnly(call)))
		.map((call) =>
			// Parti avant l'heure annoncée : elle est encore à venir, et l'arrêt déjà derrière le véhicule.
			call.expectedTime !== undefined && Date.parse(call.expectedTime) > now
				? { ...call, expectedTime: withOffsetOf(call.expectedTime, journey.position.recordedAt) }
				: call,
		);
	const stillPassed = known.passedCalls?.filter((call) => call.stopOrder < nextOrder) ?? [];

	const passedCalls = [...stillPassed, ...newlyPassed];
	return passedCalls.length > 0 ? passedCalls : undefined;
}
