import { localIdOf, type VehicleJourney, type VehicleJourneyCall } from "@bus-tracker/contracts";

/** Course telle que le serveur la garde en mémoire : celle du provider, rattachée aux entités de la base. */
export type DisposeableVehicleJourney = Pick<
	VehicleJourney,
	| "id"
	| "direction"
	| "destination"
	| "calls"
	| "position"
	| "occupancy"
	| "pathRef"
	| "cancelledPathRef"
	| "isAdded"
	| "journeyRef"
	| "missionCode"
	| "voitureNumber"
	| "wheelchairAccessible"
	| "bikesAllowed"
	| "serviceDate"
	| "updatedAt"
> & {
	/** Code pays ISO 3166-1 alpha-2 hérité du réseau (défaut "FR" en base). */
	countryCode: string;
	lineId?: number;
	networkId: number;
	vehicle?: { id?: number; number: string };
	passedCalls?: VehicleJourneyCall[];
};

type Direction = NonNullable<VehicleJourney["direction"]>;

export const effectiveTime = (call: Pick<VehicleJourneyCall, "aimedTime" | "expectedTime">) =>
	call.expectedTime ?? call.aimedTime;

export const minutesUntil = (call: Pick<VehicleJourneyCall, "aimedTime" | "expectedTime">, nowMs: number) =>
	(Date.parse(effectiveTime(call)) - nowMs) / 60_000;

/** Sens au format GTFS (`direction_id`), tel que le stockent l'activité et les girouettes. */
export const directionIdOf = (direction: Direction | undefined) =>
	direction === undefined ? undefined : direction === "OUTBOUND" ? 0 : 1;

export const directionOfId = (directionId: number | null): Direction | null =>
	directionId === null ? null : directionId === 0 ? "OUTBOUND" : "INBOUND";

/** Identifiant GTFS de la course, tel que le stocke l'activité. */
export const tripIdOf = (journeyRef: string) => localIdOf(journeyRef, "ServiceJourney") ?? journeyRef;

export const serviceDateOf = (journey: Pick<DisposeableVehicleJourney, "serviceDate">) =>
	(journey.serviceDate ? Temporal.PlainDate.from(journey.serviceDate) : Temporal.Now.plainDateISO()).toString();
