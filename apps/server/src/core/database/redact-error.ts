import { DrizzleQueryError } from "drizzle-orm/errors";

/** Erreur de requête sans ses paramètres, qui peuvent porter des données personnelles (jetons, adresses). */
export function redactError(error: unknown) {
	if (!(error instanceof DrizzleQueryError)) return error;
	const redacted = new Error(`Failed query: ${error.query}`, { cause: error.cause });
	redacted.stack = error.stack?.replace(error.message, redacted.message);
	return redacted;
}
