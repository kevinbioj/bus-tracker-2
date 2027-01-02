import { type StopEquipment, stopEquipmentSchema, stopEquipmentsKey } from "@bus-tracker/contracts";

import { redis } from "../redis.js";
import { resolveStop } from "./stop-area-service.js";

const equipmentsSchema = stopEquipmentSchema.array();

export async function findStopEquipments(ref: string): Promise<StopEquipment[] | undefined> {
	const stop = await resolveStop(ref);
	if (stop === undefined) return undefined;

	const rawEquipments = await redis.get(stopEquipmentsKey(stop.stopArea.ref));
	if (rawEquipments === null) return [];

	const equipments = equipmentsSchema.assert(JSON.parse(rawEquipments));
	if (stop.stopPointRef === undefined) return equipments;
	return equipments.filter(({ stopPointRefs }) => stopPointRefs?.some((ref) => stop.stopRefs.has(ref)) ?? true);
}
