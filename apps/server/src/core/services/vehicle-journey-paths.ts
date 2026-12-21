import type { VehicleJourneyPaths } from "@bus-tracker/contracts";

import type { DisposeableVehicleJourney } from "../journey.js";
import { assertRedisConnected, redis } from "../redis.js";

export async function findPath(pathRef: string) {
	assertRedisConnected("Paths");
	const rawPath = await redis.get(pathRef);
	return rawPath !== null ? JSON.parse(rawPath) : undefined;
}

export async function findJourneyPaths(journey: DisposeableVehicleJourney) {
	if (journey.pathRef === undefined) return undefined;
	assertRedisConnected("Paths");

	const refs = journey.cancelledPathRef !== undefined ? [journey.pathRef, journey.cancelledPathRef] : [journey.pathRef];
	const [rawPath, rawCancelledPath] = await redis.mget(...refs);

	// Les tracés expirent d'eux-mêmes : une course encore suivie peut en avoir perdu le sien si son
	// producteur a cessé de le republier.
	if (rawPath === null || rawPath === undefined) return undefined;

	const paths: VehicleJourneyPaths = { path: JSON.parse(rawPath) };
	if (rawCancelledPath !== null && rawCancelledPath !== undefined) {
		paths.cancelled = JSON.parse(rawCancelledPath);
	}
	return paths;
}
