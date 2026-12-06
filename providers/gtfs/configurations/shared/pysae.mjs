import { isPysaeStale } from "./staleness.mjs";

const PYSAE_API = "https://api.pysae.com/api/v4";

/** @returns {Partial<import('../../src/model/source.ts').SourceOptions>} */
export const pysae = (group, { additionalRealtimeResourceHrefs = [] } = {}) => ({
	staticResourceHref: `${PYSAE_API}/groups/${group}/gtfs/pub`,
	isStaticResourceStale: isPysaeStale,
	realtimeResourceHrefs: [`${PYSAE_API}/groups/${group}/gtfs-rt`, ...additionalRealtimeResourceHrefs],
	mode: "NO-TU",
	excludeScheduled: true,
	getVehicleRef: (vehicle) => vehicle?.label,
});
