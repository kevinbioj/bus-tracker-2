import { generateKeyPairSync, verify } from "node:crypto";
import { createServer, type Http2Server, type IncomingHttpHeaders, type ServerHttp2Stream } from "node:http2";
import type { AddressInfo } from "node:net";
import { afterAll, beforeAll, beforeEach, describe, expect, it, vi } from "vitest";

import { createApnsClient } from "./apns.js";

type Received = { origin: string; headers: IncomingHttpHeaders; body: string };
type Reply = { status: number; reason?: string };

const { privateKey, publicKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
const credentials = {
	key: privateKey.export({ type: "pkcs8", format: "pem" }).toString(),
	keyId: "KEY",
	teamId: "TEAM",
};
const push = { priority: 5 as const, aps: { event: "update" } };

const servers: Http2Server[] = [];
let received: Received[] = [];
const replies: Record<string, Reply> = {};

async function listen(name: string) {
	const server = createServer();
	server.on("stream", (stream: ServerHttp2Stream, headers) => {
		let body = "";
		stream.setEncoding("utf8");
		stream.on("data", (chunk: string) => {
			body += chunk;
		});
		stream.on("end", () => {
			received.push({ origin: name, headers, body });
			const { status, reason } = replies[name]!;
			stream.respond({ ":status": status });
			stream.end(reason !== undefined ? JSON.stringify({ reason }) : undefined);
		});
	});
	servers.push(server);
	await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
	return `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
}

let origins: [string, string];
let client: ReturnType<typeof createApnsClient>;

beforeAll(async () => {
	origins = [await listen("production"), await listen("sandbox")];
	vi.spyOn(console, "error").mockImplementation(() => {});
});

beforeEach(() => {
	received = [];
	replies.production = { status: 200 };
	replies.sandbox = { status: 200 };
	client?.close();
	client = createApnsClient(credentials, "app.id", origins);
});

afterAll(() => {
	client.close();
	for (const server of servers) server.close();
});

describe("createApnsClient", () => {
	it("sends a signed live activity push", async () => {
		expect(await client.send("abcd", push)).toBe("delivered");
		const [{ headers, body }] = received as [Received];
		expect(headers).toMatchObject({
			":path": "/3/device/abcd",
			"apns-push-type": "liveactivity",
			"apns-topic": "app.id.push-type.liveactivity",
			"apns-priority": "5",
		});
		expect(JSON.parse(body)).toEqual({ aps: push.aps });

		const [header, claims, signature] = headers.authorization!.replace("bearer ", "").split(".") as [
			string,
			string,
			string,
		];
		const key = { key: publicKey, dsaEncoding: "ieee-p1363" as const };
		expect(verify("sha256", Buffer.from(`${header}.${claims}`), key, Buffer.from(signature, "base64url"))).toBe(true);
	});

	it("falls back to the sandbox, and remembers it", async () => {
		replies.production = { status: 400, reason: "BadDeviceToken" };
		expect(await client.send("abcd", push)).toBe("delivered");
		expect(await client.send("abcd", push)).toBe("delivered");
		expect(received.map(({ origin }) => origin)).toEqual(["production", "sandbox", "sandbox"]);
	});

	it("gives up on a token Apple no longer knows", async () => {
		replies.production = { status: 410, reason: "Unregistered" };
		expect(await client.send("abcd", push)).toBe("rejected");
		replies.production = { status: 400, reason: "BadDeviceToken" };
		replies.sandbox = { status: 400, reason: "BadDeviceToken" };
		expect(await client.send("abcd", push)).toBe("rejected");
	});

	it("can retry after a refusal or an outage", async () => {
		replies.production = { status: 429, reason: "TooManyRequests" };
		expect(await client.send("abcd", push)).toBe("failed");
		const unreachable = createApnsClient(credentials, "app.id", ["http://127.0.0.1:1", "http://127.0.0.1:1"]);
		expect(await unreachable.send("abcd", push)).toBe("failed");
	});
});
