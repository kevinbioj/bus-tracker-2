import type { DataSourceRealtimeFeed, DataSourceStaticFeed, DataSourceStatus } from "@bus-tracker/contracts";

import type { DataSourceEntity } from "../database/schema.js";

/** Les providers se manifestent toutes les cinq minutes : au-delà, celui-ci est arrêté ou injoignable. */
const PROVIDER_SILENCE_MS = 15 * 60 * 1000;

export type DataSourceHealth = {
	/** `null` si l'état est inconnu : aucun indicateur ne doit alors être affiché. */
	status: DataSourceStatus | null;
	/** Dernier signe de vie du provider, s'il a cessé d'émettre. L'état des flux n'est alors plus fiable. */
	interruptedSince: Temporal.Instant | null;
	/** Absente du dernier inventaire de son provider : elle a été retirée de sa configuration. */
	withdrawn: boolean;
};

type AssessedDataSource = Pick<DataSourceEntity, "providerId" | "lastSeenAt" | "staticFeed" | "realtimeFeeds">;

function getFeedsStatus(dataSource: AssessedDataSource): DataSourceStatus | null {
	const staticStatus = (dataSource.staticFeed as DataSourceStaticFeed).health?.status;
	const realtimeStatuses = (dataSource.realtimeFeeds as DataSourceRealtimeFeed[]).map(({ health }) => health?.status);

	// Sans horaires théoriques, le temps réel ne se rattache plus à rien.
	if (staticStatus === "UNAVAILABLE" || staticStatus === "EXPIRED") return "DOWN";
	if (staticStatus === "UPDATE_FAILED") return "DEGRADED";
	if (realtimeStatuses.some((status) => status === "UNAVAILABLE" || status === "FROZEN")) return "DEGRADED";

	// Un flux encore jamais lu, au démarrage du provider, ne permet pas d'affirmer que tout fonctionne.
	return staticStatus === undefined || realtimeStatuses.includes(undefined) ? null : "OK";
}

/**
 * Évalue ensemble les sources connues, un provider annonçant toujours toutes les siennes à la fois :
 * celle qui manque à son dernier inventaire a été retirée de sa configuration, elle n'est pas en panne.
 *
 * @param listeningSince Début d'écoute du serveur, dont l'arrêt ne doit pas passer pour celui des providers.
 */
export function assessDataSources<T extends AssessedDataSource>(
	dataSources: T[],
	now: Temporal.Instant,
	listeningSince: Temporal.Instant,
): (T & { health: DataSourceHealth })[] {
	const providerSeenAt = new Map<string, number>();
	for (const { providerId, lastSeenAt } of dataSources) {
		providerSeenAt.set(providerId, Math.max(providerSeenAt.get(providerId) ?? 0, lastSeenAt.epochMilliseconds));
	}

	return dataSources.map((dataSource) => {
		const seenAt = providerSeenAt.get(dataSource.providerId) ?? 0;
		const withdrawn = dataSource.lastSeenAt.epochMilliseconds < seenAt;
		const status = withdrawn ? null : getFeedsStatus(dataSource);
		const silentSince = Math.max(seenAt, listeningSince.epochMilliseconds);
		const interrupted = status !== null && now.epochMilliseconds - silentSince > PROVIDER_SILENCE_MS;

		return {
			...dataSource,
			health: {
				status: interrupted ? "DOWN" : status,
				interruptedSince: interrupted ? dataSource.lastSeenAt : null,
				withdrawn,
			},
		};
	});
}
