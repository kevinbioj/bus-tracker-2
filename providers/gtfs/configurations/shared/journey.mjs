export const lastServedStopName = (journey) => journey?.calls.findLast((call) => call.status !== "SKIPPED")?.stop.name;
