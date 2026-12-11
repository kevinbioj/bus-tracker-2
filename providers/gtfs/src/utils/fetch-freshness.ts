import { USER_AGENT } from "../constants.js";
import { getAuthHeaders, type SourceAuth } from "./auth.js";

export type ResourceFreshness = {
	lastModified: string | null;
	etag: string | null;
};

function normalizeEtag(etag: string | null) {
	return etag?.replace(/^W\//, "").replace(/-(gzip|br|deflate|zstd)"$/, '"') ?? null;
}

export function readFreshness(headers: Headers): ResourceFreshness {
	return {
		lastModified: headers.get("Last-Modified"),
		etag: normalizeEtag(headers.get("ETag")),
	};
}

export async function fetchFreshness(href: string, auth?: SourceAuth, method: "HEAD" | "GET" = "HEAD") {
	const response = await fetch(href, {
		headers: {
			"User-Agent": USER_AGENT,
			...getAuthHeaders(auth),
		},
		method,
		signal: AbortSignal.timeout(30_000),
	});
	await response.body?.cancel();

	if (!response.ok) {
		throw new Error(`Unable to get response from '${href}' (status ${response.status}).`);
	}

	return readFreshness(response.headers);
}
