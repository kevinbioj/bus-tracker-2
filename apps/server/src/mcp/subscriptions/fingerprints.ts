import { findLineDetails } from "../../core/services/line-details-service.js";
import { findLineAlerts } from "../../core/services/service-alert-service.js";
import { buildStopDepartures } from "../../core/services/stop-board-service.js";
import type { Fingerprinter } from "./poll-watcher.js";

export const stopDeparturesFingerprint: Fingerprinter = async (stopRef) => {
	const result = await buildStopDepartures(stopRef, "departures");
	return "error" in result ? undefined : JSON.stringify(result.payload.departures);
};

export const lineAlertsFingerprint: Fingerprinter = async (lineId) => {
	const line = await findLineDetails(Number(lineId));
	return line === undefined ? undefined : JSON.stringify(await findLineAlerts(line));
};
