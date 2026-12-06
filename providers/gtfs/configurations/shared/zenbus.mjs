import { netexLineRef, netexStopRef, nthIndexOf } from "./refs.mjs";
import { isZenbusStale } from "./staleness.mjs";

const tabletNumberOf = (vehicleId) => vehicleId.slice(nthIndexOf(vehicleId, ":", 2) + 1, nthIndexOf(vehicleId, ":", 3));

/**
 * @param {string} dataset
 * @param {{ vehicles?: Map<string, string> }} [options] numéro de tablette Zenbus → numéro de parc
 * @returns {Partial<import('../../src/model/source.ts').SourceOptions>}
 */
export const zenbus = (dataset, { vehicles } = {}) => ({
	staticResourceHref: `https://zenbus.net/gtfs/static/download.zip?dataset=${dataset}`,
	isStaticResourceStale: isZenbusStale,
	realtimeResourceHrefs: [`https://zenbus.net/gtfs/rt/poll.proto?dataset=${dataset}`],
	maxVehiclePositionAgeMs: 10 * 60_000,
	mode: "NO-TU",
	excludeScheduled: true,
	getVehicleRef: (vehicle) =>
		vehicles !== undefined && vehicle?.id !== undefined ? vehicles.get(tabletNumberOf(vehicle.id)) : undefined,
	mapLineRef: netexLineRef,
	mapStopRef: netexStopRef,
});
