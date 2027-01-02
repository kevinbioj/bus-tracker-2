import { type } from "arktype";

export const stopEquipmentsKey = (stopAreaRef: string) => `${stopAreaRef}:StopEquipments`;

export const stopEquipmentTypes = ["ELEVATOR", "ESCALATOR", "MOVING_WALKWAY"] as const;
export const stopEquipmentStatuses = ["IN_SERVICE", "OUT_OF_SERVICE", "UNKNOWN"] as const;
export const stopEquipmentCauses = ["FAILURE", "WORKS", "MAINTENANCE", "VANDALISM"] as const;

export const stopEquipmentSchema = type({
	id: "string",
	type: type.enumerated(...stopEquipmentTypes),
	status: type.enumerated(...stopEquipmentStatuses),
	"name?": "string",
	"description?": "string",
	"cause?": type.enumerated(...stopEquipmentCauses),
	"expectedReturnAt?": "string.date.iso",
	"stopPointRefs?": "string[]",
});

export type StopEquipment = typeof stopEquipmentSchema.infer;
