import { resolveStop as resolveStopRef } from "../../core/services/stop-area-service.js";
import { ToolFailure } from "../define-tool.js";

export async function resolveStop(ref: string) {
	const stop = await resolveStopRef(ref);
	if (stop === undefined) {
		throw new ToolFailure(`No stop found for ref "${ref}". Use search_stops or find_stops_nearby.`);
	}
	return stop;
}
