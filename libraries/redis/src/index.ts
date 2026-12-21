import { captureException } from "@bus-tracker/monitoring";
import { RedisClient } from "bun";

export type CreateRedisClientOptions = {
	name?: string;
};

const MAX_RECONNECT_DELAY_MS = 5_000;

type ConnectionState = { started: boolean; waiters: (() => void)[] };

const states = new WeakMap<RedisClient, ConnectionState>();

function connectionUrl() {
	const url = process.env.REDIS_SOCK
		? new URL(`redis+unix://${process.env.REDIS_SOCK}`)
		: new URL(process.env.REDIS_URL ?? "redis://127.0.0.1:6379");
	if (process.env.REDIS_USERNAME) url.username = process.env.REDIS_USERNAME;
	if (process.env.REDIS_PASSWORD) url.password = process.env.REDIS_PASSWORD;
	return url;
}

export function createRedisClient({ name }: CreateRedisClientOptions = {}) {
	const label = name === undefined ? "Redis" : `Redis <${name}>`;

	const client = new RedisClient(connectionUrl(), {
		autoReconnect: false,
		enableOfflineQueue: false,
		tls: process.env.REDIS_TLS === "true",
	});
	const state: ConnectionState = { started: false, waiters: [] };
	states.set(client, state);

	let unavailableSince: number | undefined;
	let retries = 0;

	client.onconnect = () => {
		retries = 0;
		if (unavailableSince !== undefined) {
			console.log(`✓ ${label} connection established after ${Date.now() - unavailableSince}ms of unavailability.`);
			unavailableSince = undefined;
		}
		for (const resolve of state.waiters.splice(0)) resolve();
	};

	client.onclose = (error) => {
		if (unavailableSince === undefined) {
			unavailableSince = Date.now();
			console.error(`✘ ${label} is unavailable, retrying connection in the background.`, error);
			captureException(error);
		}
		const delay = Math.min(2 ** retries * 100, MAX_RECONNECT_DELAY_MS) + Math.floor(Math.random() * 200);
		retries += 1;
		setTimeout(() => client.connect().catch(() => {}), delay);
	};

	return client;
}

export function whenConnected(client: RedisClient) {
	const state = states.get(client)!;
	if (client.connected) return Promise.resolve();
	const connected = new Promise<void>((resolve) => state.waiters.push(resolve));
	if (!state.started) {
		state.started = true;
		client.connect().catch(() => {});
	}
	return connected;
}

export type { RedisClient };
