import { useCache } from "../../utils/use-cache.js";

/**
 * Durée pendant laquelle le worker garde réseaux, lignes et véhicules déjà importés. Les fonctions
 * d'import ne font qu'insérer ce qui manque : pour une référence connue, leur réponse ne change
 * qu'au gré d'un éditeur (archivage, réglages du réseau, numéro d'un véhicule), qui n'est donc
 * répercuté sur les courses qu'à l'expiration de l'entrée.
 */
export const REFERENCE_CACHE_TTL_MS = 60_000;

export function createReferenceCache<Input, Entity>({
	ttlMs,
	keyOf,
	keysOf,
}: {
	ttlMs: number;
	keyOf: (input: Input) => string;
	keysOf: (entity: Entity) => string[];
}) {
	const cache = useCache<Entity>(ttlMs);
	const cacheKey = (networkId: number, key: string) => `${networkId}|${key}`;

	return async (networkId: number, inputs: Iterable<Input>, importMissing: (inputs: Input[]) => Promise<Entity[]>) => {
		const entities = new Map<string, Entity>();
		const missing = new Map<string, Input>();

		for (const input of inputs) {
			const key = keyOf(input);
			const cached = cache.get(cacheKey(networkId, key));
			if (cached !== undefined) entities.set(key, cached);
			else missing.set(key, input);
		}

		if (missing.size > 0) {
			for (const entity of await importMissing([...missing.values()])) {
				for (const key of keysOf(entity)) {
					cache.set(cacheKey(networkId, key), entity);
					entities.set(key, entity);
				}
			}
		}

		return entities;
	};
}
