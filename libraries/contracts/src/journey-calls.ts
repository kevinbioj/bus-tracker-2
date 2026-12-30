import { type } from "arktype";

import { journeyFaresSchema } from "./journey-fares.js";
import { vehicleJourneyCallStatusEnum } from "./vehicle-journeys.js";

export const journeyCallsRequestChannel = (providerId: string) => `journey-calls:request:${providerId}`;

export const JOURNEY_CALLS_REPLY_CHANNEL = "journey-calls:reply";

export const journeyCallsRequestSchema = type({
	requestId: "string",
	journeys: type({ journeyRef: "string", serviceDate: "string.date" }).array(),
	"fares?": "boolean",
	"expiresAt?": "number",
});

export type JourneyCallsRequest = typeof journeyCallsRequestSchema.infer;

export const journeyCallsReplyCallSchema = type({
	aimedTime: "string.date.iso",
	"expectedTime?": "string.date.iso",
	// Comme dans `vehicleJourneyCallSchema` : l'arrivée, seulement si elle diffère du départ.
	"aimedArrivalTime?": "string.date.iso",
	"expectedArrivalTime?": "string.date.iso",
	stopRef: "string",
	stopName: "string",
	stopOrder: "number>=0",
	callStatus: vehicleJourneyCallStatusEnum,
});

export type JourneyCallsReplyCall = typeof journeyCallsReplyCallSchema.infer;

export const journeyCallsReplySchema = type({
	requestId: "string",
	journeys: type({
		journeyRef: "string",
		serviceDate: "string.date",
		"calls?": journeyCallsReplyCallSchema.array(),
		"fares?": journeyFaresSchema,
	}).array(),
});

export type JourneyCallsReply = typeof journeyCallsReplySchema.infer;
