import { getEpochMsFromSecs } from "../cache/temporal-cache.js";

import type { Gtfs } from "./gtfs.js";
import type { Journey } from "./journey.js";
import type { Trip } from "./trip.js";

const MAX_LAYOVER_SECS = 3600;

const blockTripsByGtfs = new WeakMap<Gtfs, Map<string, Trip[]>>();

function getBlockTrips(gtfs: Gtfs) {
	let blockTrips = blockTripsByGtfs.get(gtfs);
	if (blockTrips === undefined) {
		blockTrips = new Map();
		for (const trip of gtfs.trips.values()) {
			if (trip.block === undefined) continue;
			const trips = blockTrips.get(trip.block);
			if (trips === undefined) blockTrips.set(trip.block, [trip]);
			else trips.push(trip);
		}
		for (const trips of blockTrips.values()) trips.sort((a, b) => a.firstArrivalSecs - b.firstArrivalSecs);
		blockTripsByGtfs.set(gtfs, blockTrips);
	}
	return blockTrips;
}

export function createBlockLayoverResolver(
	gtfs: Gtfs,
	nowMs: number,
	isCanceled: (date: Temporal.PlainDate, trip: Trip) => boolean,
) {
	const blockTrips = getBlockTrips(gtfs);
	const layovers = new Map<string, { previousTrip: Trip; nextTrip: Trip } | undefined>();

	const resolve = (block: string, date: Temporal.PlainDate) => {
		let previousTrip: Trip | undefined;
		for (const trip of blockTrips.get(block) ?? []) {
			if (!trip.service.runsOn(date)) continue;
			if (getEpochMsFromSecs(date, trip.firstArrivalSecs, trip.route.agency.timeZone) <= nowMs) {
				previousTrip = trip;
				continue;
			}
			if (previousTrip === undefined) return;
			if (isCanceled(date, trip)) continue;
			if (trip.firstDepartureSecs - previousTrip.lastArrivalSecs >= MAX_LAYOVER_SECS) return;
			return { previousTrip, nextTrip: trip };
		}
	};

	return (journey: Journey) => {
		const block = journey.trip.block;
		if (block === undefined || nowMs >= journey.firstCallArrivalMs) return;

		const key = `${journey.date}:${block}`;
		let layover = layovers.get(key);
		if (layover === undefined && !layovers.has(key)) {
			layover = resolve(block, journey.date);
			layovers.set(key, layover);
		}
		return layover?.nextTrip === journey.trip ? layover.previousTrip : undefined;
	};
}
