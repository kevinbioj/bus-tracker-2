import { randomUUID } from "node:crypto";
import { ArkErrors } from "arktype";

import { redis, subscribe } from "./redis.js";

/**
 * Demande/réponse sur Redis : la demande est publiée sur le canal du provider, la réponse revient sur
 * un canal partagé, rapprochée par `requestId`. Un seul abonnement permanent sert toutes les demandes.
 * Sans réponse dans le délai, ou Redis indisponible, la demande aboutit à `undefined`.
 */
export function createRedisRpc<Reply extends { requestId: string }>({
	name,
	replyChannel,
	replySchema,
	timeoutMs,
}: {
	name: string;
	replyChannel: string;
	replySchema: (value: unknown) => Reply | ArkErrors;
	timeoutMs: number;
}) {
	const pending = new Map<string, (reply: Reply | undefined) => void>();
	let subscribed: Promise<void> | undefined;

	const settle = (requestId: string, reply: Reply | undefined) => {
		const resolve = pending.get(requestId);
		if (resolve === undefined) return;
		pending.delete(requestId);
		resolve(reply);
	};

	const onReply = (message: string) => {
		const reply = replySchema(JSON.parse(message));
		if (reply instanceof ArkErrors) {
			console.warn(`⚠ Rejected a malformed ${name} reply:`, reply.toString());
			return;
		}
		settle(reply.requestId, reply);
	};

	const ensureSubscribed = () => {
		subscribed ??= subscribe(replyChannel, onReply).catch((error) => {
			subscribed = undefined;
			throw error;
		});
		return subscribed;
	};

	return (
		channel: string,
		request: Record<string, unknown>,
		requestTimeoutMs = timeoutMs,
	): Promise<Reply | undefined> => {
		if (!redis.connected) return Promise.resolve(undefined);

		const requestId = randomUUID();
		const reply = new Promise<Reply | undefined>((resolve) => {
			pending.set(requestId, resolve);
			setTimeout(() => settle(requestId, undefined), requestTimeoutMs).unref();
		});

		ensureSubscribed()
			.then(() =>
				redis.publish(channel, JSON.stringify({ ...request, requestId, expiresAt: Date.now() + requestTimeoutMs })),
			)
			.catch((error) => {
				console.error(`✘ Failed to send a ${name} request:`, error);
				settle(requestId, undefined);
			});

		return reply;
	};
}
