import { isRefOf } from "@bus-tracker/contracts";
import type { MiddlewareHandler } from "hono";
import { bodyLimit } from "hono/body-limit";
import { validator } from "hono/validator";
import { type core, type ZodObject, z } from "zod";

export const MAX_NETWORK_IDS = 10;
export const MAX_LINE_IDS = 50;

const MAX_DATABASE_ID = 2_147_483_647;

export const idSchema = z.coerce.number().int().min(0).max(MAX_DATABASE_ID);

export const jsonIdSchema = z.number().int().min(0).max(MAX_DATABASE_ID);

export const bulkDeleteSchema = z.object({ ids: z.array(jsonIdSchema).min(1).max(1000) });

export const idListSchema = (max: number) =>
	z
		.union([idSchema, z.array(idSchema).max(max)])
		.optional()
		.transform((values) => (typeof values === "number" ? [values] : values));

export const boundsQueryShape = {
	swLat: z.coerce.number().min(-90).max(90),
	swLon: z.coerce.number().min(-180).max(180),
	neLat: z.coerce.number().min(-90).max(90),
	neLon: z.coerce.number().min(-180).max(180),
};

export const BOUNDS_ERROR = { message: "South-west bounds must not exceed north-east bounds." };

export const isOrderedBounds = (bounds: { swLat: number; swLon: number; neLat: number; neLon: number }) =>
	bounds.swLat <= bounds.neLat && bounds.swLon <= bounds.neLon;

export const journeyDateQueryShape = {
	journeyRef: z
		.string()
		.max(512)
		.refine((ref) => isRefOf(ref, "ServiceJourney"), { message: "Not a service journey ref." }),
	serviceDate: z.iso.date(),
};

const createValidator =
	<Target extends "json" | "param" | "query">(target: Target, code: string, invalid: string) =>
	<Shape extends core.$ZodShape, Config extends core.$ZodObjectConfig>(schema: ZodObject<Shape, Config>) =>
		validator(target, (values, c) => {
			const parsed = schema.safeParse(values);
			if (!parsed.success) {
				c.status(400);
				return c.json({
					status: 400,
					code,
					message: `${invalid}, please check "issues" for more information.`,
					issues: parsed.error.issues,
				});
			}
			return parsed.data;
		});

const validateJson = createValidator("json", "INVALID_JSON_PAYLOAD", "JSON payload is invalid");

const DEFAULT_MAX_BODY_BYTES = 16 * 1024;

export const createJsonValidator = <Shape extends core.$ZodShape, Config extends core.$ZodObjectConfig>(
	schema: ZodObject<Shape, Config>,
	maxBodyBytes = DEFAULT_MAX_BODY_BYTES,
) => {
	const limit = bodyLimit({ maxSize: maxBodyBytes });
	const validate = validateJson(schema);
	return ((c, next) => limit(c, () => validate(c, next) as Promise<void>)) as MiddlewareHandler as typeof validate;
};
export const createParamValidator = createValidator("param", "INVALID_PATH_PARAMETERS", "Path parameters are invalid");
export const createQueryValidator = createValidator(
	"query",
	"INVALID_QUERY_PARAMETERS",
	"Query parameters are invalid",
);
