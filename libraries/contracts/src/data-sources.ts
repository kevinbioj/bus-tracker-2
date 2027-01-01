import { type } from "arktype";

/** Canal Redis sur lequel les providers publient l'inventaire de leurs sources de données. */
export const DATA_SOURCES_CHANNEL = "data-sources";

export const dataSourceKindEnum = type("'GTFS'");

export const dataSourceRealtimeEntityTypes = [
	"TRIP_UPDATES",
	"VEHICLE_POSITIONS",
	"TRIP_MODIFICATIONS",
	"SERVICE_ALERTS",
] as const;

export const dataSourceRealtimeEntityTypeEnum = type.enumerated(...dataSourceRealtimeEntityTypes);
export type DataSourceRealtimeEntityType = typeof dataSourceRealtimeEntityTypeEnum.infer;

/**
 * - `UPDATE_FAILED` : la mise à jour échoue, les horaires déjà chargés restent utilisés ;
 * - `EXPIRED` : le GTFS chargé ne couvre plus la date du jour ;
 * - `UNAVAILABLE` : aucun GTFS n'a pu être chargé.
 */
export const dataSourceStaticFeedStatuses = ["OK", "UPDATE_FAILED", "EXPIRED", "UNAVAILABLE"] as const;

/**
 * - `EMPTY` : le flux répond sans rien contenir, ce qui est normal hors service ;
 * - `FROZEN` : le flux répond mais son horodatage n'avance plus ;
 * - `UNAVAILABLE` : le flux est en erreur ou illisible.
 */
export const dataSourceRealtimeFeedStatuses = ["OK", "EMPTY", "FROZEN", "UNAVAILABLE"] as const;

export type DataSourceStaticFeedStatus = (typeof dataSourceStaticFeedStatuses)[number];
export type DataSourceRealtimeFeedStatus = (typeof dataSourceRealtimeFeedStatuses)[number];

export const dataSourceStaticFeedSchema = type({
	href: "string",
	"lastModified?": "string | null",
	"importedAt?": "string.date.iso",
	/** Absent tant que le provider ne peut pas conclure, ou s'il ne publie pas encore cet état. */
	"health?": {
		status: type.enumerated(...dataSourceStaticFeedStatuses),
		"since?": "string.date.iso",
	},
});

export type DataSourceStaticFeed = typeof dataSourceStaticFeedSchema.infer;

export const dataSourceRealtimeFeedSchema = type({
	href: "string",
	/** Types d'entités effectivement observés dans le flux. Vide tant que rien n'a été lu. */
	"entityTypes?": dataSourceRealtimeEntityTypeEnum.array(),
	/** Absent tant que le provider ne peut pas conclure, ou s'il ne publie pas encore cet état. */
	"health?": {
		status: type.enumerated(...dataSourceRealtimeFeedStatuses),
		"since?": "string.date.iso",
	},
});

export type DataSourceRealtimeFeed = typeof dataSourceRealtimeFeedSchema.infer;

export const dataSourceLicenseSchema = type({
	name: "string",
	"url?": "string",
});

export type DataSourceLicense = typeof dataSourceLicenseSchema.infer;

export const dataSourceEquipmentFeedSchema = type({
	href: "string",
	"license?": dataSourceLicenseSchema,
});

export type DataSourceEquipmentFeed = typeof dataSourceEquipmentFeedSchema.infer;

/**
 * Inventaire d'une source de données telle qu'elle est réellement consommée par un provider.
 * Publié périodiquement par le provider, persisté par le serveur, affiché en attributions.
 * Les URLs sont expurgées de leurs secrets par le provider avant publication.
 */
export const dataSourceManifestSchema = type({
	kind: dataSourceKindEnum,
	/** Identifiant de la configuration du provider (ex. « rouen »). */
	providerId: "string",
	/** Identifiant de la source au sein de la configuration (ex. « tcar »). */
	sourceId: "string",
	/**
	 * Réseaux alimentés par la source : une source peut en alimenter plusieurs. Vide tant que le
	 * provider les ignore, le serveur conserve alors ceux qu'il connaît.
	 */
	networkRefs: "string[]",
	staticFeed: dataSourceStaticFeedSchema,
	realtimeFeeds: dataSourceRealtimeFeedSchema.array(),
	"equipmentFeeds?": dataSourceEquipmentFeedSchema.array(),
	"license?": dataSourceLicenseSchema,
	/**
	 * Vrai si la source requiert une authentification, qu'elle passe par des en-têtes ou par une clé
	 * portée par l'URL. Les identifiants eux-mêmes ne sont jamais publiés.
	 */
	authenticated: "boolean",
	updatedAt: "string.date.iso",
});

export type DataSourceManifest = typeof dataSourceManifestSchema.infer;

export const dataSourceStatuses = ["OK", "DEGRADED", "DOWN"] as const;
export type DataSourceStatus = (typeof dataSourceStatuses)[number];

/** État d'ensemble de plusieurs sources. Celles dont l'état est inconnu (`null`) ne comptent pas. */
export function combineDataSourceStatuses(statuses: (DataSourceStatus | null)[]): DataSourceStatus | null {
	const known = new Set(statuses.filter((status) => status !== null));
	if (known.size === 0) return null;
	const [status] = known;
	return known.size === 1 && status !== undefined ? status : "DEGRADED";
}
