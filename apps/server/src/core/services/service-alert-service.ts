import {
	isServiceAlertActive,
	SERVICE_ALERTS_KEY,
	type ServiceAlert,
	type ServiceAlertInformedEntity,
	serviceAlertSchema,
	serviceAlertsSnapshotEnvelopeSchema,
} from "@bus-tracker/contracts";
import { ArkErrors } from "arktype";
import { useCache } from "../../utils/use-cache.js";
import type { DisposeableVehicleJourney } from "../journey.js";
import { redis } from "../redis.js";
import { resolveLineRefs, resolveNetworkIds } from "./ref-service.js";
import { type AlertScope, compareByRelevance, relevanceOf } from "./service-alert-relevance.js";
import type { StopArea } from "./stop-area-service.js";

/**
 * Âge au-delà duquel l'instantané d'une source est tenu pour abandonné : son provider le réécrit au
 * moins chaque minute tant qu'il tourne, et un provider arrêté ne doit pas laisser d'alertes derrière lui.
 */
const SNAPSHOT_MAX_AGE_MS = 10 * 60_000;

/** Alerte telle que servie au client : ce qu'elle vise n'a servi qu'au rapprochement. */
export type ExposedServiceAlert = Omit<ServiceAlert, "informedEntities"> & {
	/** Rang de l'alerte pour ce qui est consulté, qui permet au client de fusionner plusieurs listes. */
	relevance: number;
};

type ResolvedInformedEntity = ServiceAlertInformedEntity & {
	/** Absent : le réseau n'existe pas (encore) en base. */
	networkId?: number;
	/** Absent : la ligne n'existe pas (encore) en base, l'entité ne désigne alors aucune ligne connue. */
	lineId?: number;
};

type LoadedServiceAlert = {
	alert: Omit<ServiceAlert, "informedEntities">;
	entities: ResolvedInformedEntity[];
};

/**
 * Les alertes changent au rythme du flux, sondé chaque minute par les providers : une demi-minute de
 * cache épargne Redis et la base sans rien retarder de sensible.
 */
const alertsCache = useCache<LoadedServiceAlert[]>(30_000);

async function loadServiceAlerts() {
	if (!redis.connected) return alertsCache.get("all") ?? [];
	return alertsCache.getOrLoad("all", readServiceAlerts);
}

async function readServiceAlerts(): Promise<LoadedServiceAlert[]> {
	const rawSnapshots = await redis.hgetall(SERVICE_ALERTS_KEY);
	const nowMs = Date.now();

	const alerts: ServiceAlert[] = [];
	const staleFields: string[] = [];
	for (const [field, rawSnapshot] of Object.entries(rawSnapshots)) {
		let snapshot: ReturnType<typeof serviceAlertsSnapshotEnvelopeSchema>;
		try {
			snapshot = serviceAlertsSnapshotEnvelopeSchema(JSON.parse(rawSnapshot));
		} catch {
			continue;
		}

		if (snapshot instanceof ArkErrors) {
			console.warn("⚠ Rejected a malformed service alerts snapshot for '%s':", field, snapshot.toString());
			continue;
		}

		if (nowMs - Date.parse(snapshot.updatedAt) > SNAPSHOT_MAX_AGE_MS) {
			staleFields.push(field);
			continue;
		}

		// Une à une : une valeur imprévue n'écarte que l'alerte qui la porte, pas toute la source.
		for (const rawAlert of snapshot.alerts) {
			const alert = serviceAlertSchema(rawAlert);
			if (alert instanceof ArkErrors) {
				console.warn("⚠ Rejected a malformed service alert from '%s':", field, alert.toString());
				continue;
			}
			alerts.push(alert);
		}
	}

	if (staleFields.length > 0) {
		void redis.send("HDEL", [SERVICE_ALERTS_KEY, ...staleFields]).catch(() => void 0);
	}

	const entities = alerts.flatMap(({ informedEntities }) => informedEntities);
	const [networkIds, lines] = await Promise.all([
		resolveNetworkIds(entities.map(({ networkRef }) => networkRef)),
		resolveLineRefs(entities.flatMap(({ lineRef }) => (lineRef !== undefined ? [lineRef] : []))),
	]);

	return alerts.map(({ informedEntities, ...alert }) => ({
		alert,
		entities: informedEntities.map((entity) => ({
			...entity,
			networkId: networkIds.get(entity.networkRef) ?? undefined,
			lineId: entity.lineRef !== undefined ? lines.get(entity.lineRef)?.id : undefined,
		})),
	}));
}

const targetsStop = (entity: ResolvedInformedEntity) =>
	entity.stopRef !== undefined || entity.stopAreaRef !== undefined;

type StopFilter = { stopAreaRef: string; stopRefs: Set<string> };

const targetsFilteredStop = (entity: ResolvedInformedEntity, stop: StopFilter) =>
	(entity.stopRef !== undefined && stop.stopRefs.has(entity.stopRef)) || entity.stopAreaRef === stop.stopAreaRef;

const targetsWholeNetwork = (entity: ResolvedInformedEntity) =>
	entity.lineRef === undefined && entity.journeyRef === undefined && !targetsStop(entity);

/** `scopeOf` : par quoi l'entité touche ce qui est consulté, `undefined` si elle ne le concerne pas. */
async function findServiceAlerts(
	scopeOf: (entity: ResolvedInformedEntity) => AlertScope | undefined,
): Promise<ExposedServiceAlert[]> {
	const nowMs = Date.now();
	return (await loadServiceAlerts())
		.flatMap(({ alert, entities }) => {
			if (!isServiceAlertActive(alert, nowMs)) return [];
			const scopes = new Set(entities.map(scopeOf).filter((scope) => scope !== undefined));
			return scopes.size > 0 ? [{ ...alert, relevance: relevanceOf(alert, scopes, nowMs) }] : [];
		})
		.sort(compareByRelevance);
}

/**
 * Info trafic d'une station, ou d'un de ses quais : ce qui vise l'arrêt lui-même — pas les lignes qui
 * le desservent, qui feraient d'un détour de ligne une alerte à chacun de ses arrêts — et ce qui vise
 * tout un réseau de la station.
 */
export function findStopAlerts(stopArea: StopArea, stopRefs: Set<string>) {
	return findServiceAlerts((entity) => {
		if (targetsStop(entity)) {
			if (!targetsFilteredStop(entity, { stopAreaRef: stopArea.ref, stopRefs })) return;
			return entity.journeyRef !== undefined ? "ONE_JOURNEY" : "STOP";
		}
		if (!targetsWholeNetwork(entity) || entity.networkId === undefined) return;
		return stopArea.networkIds.includes(entity.networkId) ? "NETWORK" : undefined;
	});
}

/**
 * Info trafic d'une course : ce qui la vise, elle, sa ligne dans son sens, ou tout son réseau. Les
 * alertes d'arrêt n'en sont pas, par cohérence avec le tableau des passages.
 */
export function findJourneyAlerts(
	journey: Pick<DisposeableVehicleJourney, "networkId" | "lineId" | "direction" | "journeyRef" | "serviceDate">,
) {
	return findServiceAlerts((entity) => {
		if (targetsStop(entity)) return;

		if (entity.journeyRef !== undefined) {
			if (entity.journeyRef !== journey.journeyRef) return;
			if (entity.serviceDate !== undefined && entity.serviceDate !== journey.serviceDate) return;
		}

		if (entity.lineRef !== undefined) {
			if (entity.lineId === undefined || entity.lineId !== journey.lineId) return;
			if (entity.direction !== undefined && entity.direction !== journey.direction) return;
		}

		if (targetsWholeNetwork(entity)) return entity.networkId === journey.networkId ? "NETWORK" : undefined;
		return entity.journeyRef !== undefined ? "JOURNEY" : "LINE";
	});
}

type LineAlertsFilter = {
	direction?: "OUTBOUND" | "INBOUND";
	stop?: StopFilter;
};

/**
 * Info trafic d'une ligne et celle de tout son réseau. Restreinte à un sens, elle écarte ce qui ne vise
 * que l'autre ; restreinte à un arrêt, elle écarte ce qui vise d'autres arrêts de la ligne et ajoute ce
 * qui vise l'arrêt lui-même.
 */
export function findLineAlerts(
	line: { networkId: number; references: string[] | null },
	{ direction, stop }: LineAlertsFilter = {},
) {
	const references = new Set(line.references ?? []);
	return findServiceAlerts((entity) => {
		if (entity.lineRef !== undefined) {
			if (!references.has(entity.lineRef)) return;
			if (direction !== undefined && entity.direction !== undefined && entity.direction !== direction) return;
			if (stop !== undefined && targetsStop(entity) && !targetsFilteredStop(entity, stop)) return;
			if (entity.journeyRef !== undefined) return "ONE_JOURNEY";
			if (targetsStop(entity)) return stop !== undefined ? "STOP" : "STOP_OF_LINE";
			return "LINE";
		}
		if (stop !== undefined && targetsStop(entity) && entity.journeyRef === undefined) {
			return targetsFilteredStop(entity, stop) ? "STOP" : undefined;
		}
		return targetsWholeNetwork(entity) && entity.networkId === line.networkId ? "NETWORK" : undefined;
	});
}
