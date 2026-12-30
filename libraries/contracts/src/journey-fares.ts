import { type } from "arktype";

export const fareMediaTypeEnum = type("'NONE'|'PAPER'|'TRANSIT_CARD'|'BANK_CARD'|'APP'");

export type FareMediaType = typeof fareMediaTypeEnum.infer;

export const journeyFareSchema = type({
	"from?": "string",
	"to?": "string",
	"bothWays?": "boolean",
	name: "string",
	amount: "number>=0",
	currency: "string",
	media: type({ type: fareMediaTypeEnum, "name?": "string", amount: "number>=0" }).array(),
});

export type JourneyFare = typeof journeyFareSchema.infer;

export const journeyFaresSchema = type({
	zones: type({ id: "string", name: "string" }).array(),
	calls: type({ stopOrder: "number>=0", zoneIds: "string[]" }).array(),
	fares: journeyFareSchema.array(),
});

export type JourneyFares = typeof journeyFaresSchema.infer;
