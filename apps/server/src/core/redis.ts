import { createRedisClient, whenConnected } from "@bus-tracker/redis";

/** Client partagé du thread. La connexion est établie en arrière-plan : le serveur reste disponible pendant une coupure. */
export const redis = createRedisClient({ name: "commands" });
void whenConnected(redis);

let subscriber: ReturnType<typeof createRedisClient> | undefined;

// Après une reconnexion, le client Redis de Bun rétablit lui-même les abonnements.
export async function subscribe(channel: string, onMessage: (message: string) => void) {
	subscriber ??= createRedisClient({ name: "subscriber" });
	await whenConnected(subscriber);
	await subscriber.subscribe(channel, (message) => {
		try {
			onMessage(message);
		} catch (error) {
			console.error(`✘ Failed to handle a message from '${channel}':`, error);
		}
	});
}

export class RedisUnavailableError extends Error {}

export function assertRedisConnected(what: string) {
	if (!redis.connected) throw new RedisUnavailableError(`${what} are temporarily unavailable.`);
}

/** `undefined` tant que Redis est indisponible : ce qu'il détient attend son retour. */
export function unlessRedisUnavailable<T>(promise: Promise<T>) {
	return promise.catch((error) => {
		if (error instanceof RedisUnavailableError) return undefined;
		throw error;
	});
}
