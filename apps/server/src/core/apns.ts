import { createPrivateKey, sign } from "node:crypto";
import { type ClientHttp2Session, connect, constants } from "node:http2";

const PRODUCTION_ORIGIN = "https://api.push.apple.com";
const SANDBOX_ORIGIN = "https://api.sandbox.push.apple.com";
const REQUEST_TIMEOUT_MS = 10_000;
const JWT_LIFETIME_MS = 45 * 60_000;

export type ApnsCredentials = {
	key: string;
	keyId: string;
	teamId: string;
};

export type LiveActivityPush = { priority: 5 | 10; aps: Record<string, unknown> };

export type ApnsResult = "delivered" | "rejected" | "failed";

const encode = (value: unknown) => Buffer.from(JSON.stringify(value)).toString("base64url");

export function createApnsClient(
	{ key, keyId, teamId }: ApnsCredentials,
	topic: string,
	[production, sandbox] = [PRODUCTION_ORIGIN, SANDBOX_ORIGIN],
) {
	const privateKey = createPrivateKey(key);
	const sessions = new Map<string, ClientHttp2Session>();
	const sandboxTokens = new Set<string>();
	let jwt: { value: string; issuedAt: number } | undefined;

	const authorization = () => {
		if (jwt === undefined || Date.now() - jwt.issuedAt > JWT_LIFETIME_MS) {
			const issuedAt = Date.now();
			const content = `${encode({ alg: "ES256", kid: keyId })}.${encode({ iss: teamId, iat: Math.floor(issuedAt / 1000) })}`;
			const signature = sign("sha256", Buffer.from(content), { key: privateKey, dsaEncoding: "ieee-p1363" });
			jwt = { value: `${content}.${signature.toString("base64url")}`, issuedAt };
		}
		return `bearer ${jwt.value}`;
	};

	const sessionTo = (origin: string) => {
		const known = sessions.get(origin);
		if (known !== undefined && !known.closed && !known.destroyed) return known;

		const session = connect(origin);
		const forget = () => {
			if (sessions.get(origin) === session) sessions.delete(origin);
		};
		session.on("error", forget);
		session.on("goaway", forget);
		session.on("close", forget);
		session.unref();
		sessions.set(origin, session);
		return session;
	};

	const post = (origin: string, token: string, { priority, aps }: LiveActivityPush) =>
		new Promise<{ status: number; reason?: string }>((resolve, reject) => {
			const request = sessionTo(origin).request({
				[constants.HTTP2_HEADER_METHOD]: "POST",
				[constants.HTTP2_HEADER_PATH]: `/3/device/${token}`,
				authorization: authorization(),
				"apns-push-type": "liveactivity",
				"apns-topic": `${topic}.push-type.liveactivity`,
				"apns-priority": String(priority),
				"apns-expiration": "0",
			});
			let status = 0;
			let body = "";
			request.setEncoding("utf8");
			request.setTimeout(REQUEST_TIMEOUT_MS, () => {
				request.close(constants.NGHTTP2_CANCEL);
				reject(new Error("APNs request timed out."));
			});
			request.on("response", (headers) => {
				status = Number(headers[constants.HTTP2_HEADER_STATUS]);
			});
			request.on("data", (chunk: string) => {
				body += chunk;
			});
			request.on("end", () => {
				try {
					resolve({ status, reason: body.length > 0 ? JSON.parse(body).reason : undefined });
				} catch {
					resolve({ status });
				}
			});
			request.on("error", reject);
			request.end(JSON.stringify({ aps }));
		});

	const send = async (token: string, push: LiveActivityPush): Promise<ApnsResult> => {
		try {
			let response = await post(sandboxTokens.has(token) ? sandbox : production, token, push);
			if (response.reason === "BadDeviceToken" && !sandboxTokens.has(token)) {
				response = await post(sandbox, token, push);
				if (response.status === 200) sandboxTokens.add(token);
			}
			if (response.status === 200) return "delivered";
			if (response.status === 410 || response.reason === "BadDeviceToken") {
				sandboxTokens.delete(token);
				return "rejected";
			}
			if (response.reason === "ExpiredProviderToken") jwt = undefined;
			console.error("✘ APNs refused a live activity update: %d %s", response.status, response.reason ?? "");
			return "failed";
		} catch (error) {
			console.error("✘ Failed to reach APNs:", error);
			return "failed";
		}
	};

	return {
		send,
		forget: (token: string) => void sandboxTokens.delete(token),
		close: () => {
			for (const session of sessions.values()) session.destroy();
			sessions.clear();
		},
	};
}

export type ApnsClient = Pick<ReturnType<typeof createApnsClient>, "send" | "forget">;
