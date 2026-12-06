import { netexLineRef, netexStopRef } from "./refs.mjs";
import { isZenbusStale } from "./staleness.mjs";

/** @returns {Partial<import('../../src/model/source.ts').SourceOptions>} */
export const zenbus = (dataset) => ({
	staticResourceHref: `https://zenbus.net/gtfs/static/download.zip?dataset=${dataset}`,
	isStaticResourceStale: isZenbusStale,
	realtimeResourceHrefs: [`https://zenbus.net/gtfs/rt/poll.proto?dataset=${dataset}`],
	maxVehiclePositionAgeMs: 10 * 60_000,
	mode: "NO-TU",
	excludeScheduled: true,
	getVehicleRef: () => undefined,
	mapLineRef: netexLineRef,
	mapStopRef: netexStopRef,
});
