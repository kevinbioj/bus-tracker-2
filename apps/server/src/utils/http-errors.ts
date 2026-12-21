import { HTTPException } from "hono/http-exception";
import type { ContentfulStatusCode } from "hono/utils/http-status";

export function httpError(status: ContentfulStatusCode, message: string) {
	return new HTTPException(status, { res: Response.json({ error: message }, { status }) });
}

export function orNotFound<T>(value: T | undefined, message: string): T {
	if (value === undefined) throw httpError(404, message);
	return value;
}
