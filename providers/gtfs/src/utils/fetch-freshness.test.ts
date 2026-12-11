import { describe, expect, it } from "vitest";

import { readFreshness } from "./fetch-freshness.js";

describe("readFreshness", () => {
	it("reads the validators as they are", () => {
		const headers = new Headers({ "Last-Modified": "Fri, 28 Aug 2026 02:14:55 GMT", ETag: '"969d4b49336dd1:0"' });

		expect(readFreshness(headers)).toEqual({
			lastModified: "Fri, 28 Aug 2026 02:14:55 GMT",
			etag: '"969d4b49336dd1:0"',
		});
	});

	it("gives a compressed response the etag of the uncompressed one", () => {
		expect(readFreshness(new Headers({ ETag: 'W/"969d4b49336dd1:0"' })).etag).toBe('"969d4b49336dd1:0"');
		expect(readFreshness(new Headers({ ETag: '"5f2a-61a502-gzip"' })).etag).toBe('"5f2a-61a502"');
	});

	it("has no etag when the server sends none", () => {
		expect(readFreshness(new Headers()).etag).toBeNull();
	});
});
