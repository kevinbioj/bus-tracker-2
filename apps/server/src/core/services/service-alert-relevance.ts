import type { ServiceAlert, ServiceAlertCause, ServiceAlertEffect, ServiceAlertSeverity } from "@bus-tracker/contracts";

/**
 * Par quoi une alerte touche ce que l'on consulte :
 * - `JOURNEY`, `STOP`, `LINE`, `NETWORK` : la course, l'arrêt, la ligne consultés, ou tout leur réseau ;
 * - `STOP_OF_LINE` : un arrêt parmi ceux de la ligne consultée ;
 * - `ONE_JOURNEY` : une course parmi celles de la ligne ou de l'arrêt consultés.
 */
export type AlertScope = "JOURNEY" | "STOP" | "LINE" | "NETWORK" | "STOP_OF_LINE" | "ONE_JOURNEY";

type RankedAlert = Pick<ServiceAlert, "cause" | "effect" | "severity" | "activePeriods" | "impactPeriods">;

const HOUR_MS = 3_600_000;
const DAY_MS = 24 * HOUR_MS;

type KnownEffect = Exclude<ServiceAlertEffect, "OTHER_EFFECT" | "UNKNOWN_EFFECT">;

const EFFECT_GRAVITY: Record<KnownEffect, number> = {
	NO_SERVICE: 100,
	SIGNIFICANT_DELAYS: 80,
	REDUCED_SERVICE: 75,
	DETOUR: 65,
	STOP_MOVED: 55,
	MODIFIED_SERVICE: 50,
	ACCESSIBILITY_ISSUE: 30,
	ADDITIONAL_SERVICE: 25,
	NO_EFFECT: 10,
};

/** Timide : beaucoup de producteurs donnent la même gravité à toutes leurs alertes. */
const SEVERITY_WEIGHT: Record<ServiceAlertSeverity, number> = {
	SEVERE: 1.2,
	WARNING: 1,
	UNKNOWN_SEVERITY: 1,
	INFO: 0.8,
};

/**
 * Des réseaux entiers (Nantes, Rennes, Grenoble, SNCF) ne disent pas l'effet de leurs alertes : la
 * gravité y est le seul indice, et son absence ne doit pas les reléguer derrière un ascenseur en panne.
 */
const UNKNOWN_EFFECT_GRAVITY: Record<ServiceAlertSeverity, number> = {
	SEVERE: 90,
	WARNING: 55,
	UNKNOWN_SEVERITY: 45,
	INFO: 35,
};

/** `TECHNICAL_PROBLEM` n'en est pas : Île-de-France Mobilités en fait sa cause par défaut. */
const UNFORESEEN_CAUSES = new Set<ServiceAlertCause>([
	"STRIKE",
	"DEMONSTRATION",
	"ACCIDENT",
	"WEATHER",
	"POLICE_ACTIVITY",
	"MEDICAL_EMERGENCY",
]);

const SCOPE_WEIGHT: Record<AlertScope, number> = {
	JOURNEY: 1.3,
	STOP: 1.2,
	LINE: 1,
	STOP_OF_LINE: 1,
	NETWORK: 0.85,
	ONE_JOURNEY: 0.6,
};

function gravityOf({ cause, effect, severity = "UNKNOWN_SEVERITY" }: RankedAlert, scope: AlertScope) {
	const isUnknown = effect === undefined || effect === "OTHER_EFFECT" || effect === "UNKNOWN_EFFECT";
	const gravity = isUnknown ? UNKNOWN_EFFECT_GRAVITY[severity] : EFFECT_GRAVITY[effect] * SEVERITY_WEIGHT[severity];
	const weighted = cause !== undefined && UNFORESEEN_CAUSES.has(cause) ? gravity * 1.15 : gravity;

	// « Service interrompu » ne vaut ici que pour un arrêt : vu de la ligne, ce n'est pas une interruption.
	return scope === "STOP_OF_LINE" ? Math.min(weighted, EFFECT_GRAVITY.STOP_MOVED) : weighted;
}

/** Une alerte est souvent diffusée bien avant que le service ne soit perturbé, parfois encore après. */
function imminenceOf({ impactPeriods = [] }: RankedAlert, nowMs: number) {
	if (impactPeriods.length === 0) return 1;

	const upcoming = impactPeriods
		.filter(({ end }) => end === undefined || nowMs < Date.parse(end))
		.map(({ start }) => (start !== undefined ? Date.parse(start) - nowMs : 0));
	if (upcoming.length === 0) return 0.2;

	const delay = Math.min(...upcoming);
	if (delay <= 0) return 1;
	if (delay <= DAY_MS) return 0.8;
	if (delay <= 7 * DAY_MS) return 0.5;
	return 0.3;
}

const startOf = ({ activePeriods }: RankedAlert) => {
	const starts = activePeriods.flatMap(({ start }) => (start !== undefined ? [Date.parse(start)] : []));
	return starts.length > 0 ? Math.min(...starts) : undefined;
};

/** L'incident du matin est une nouvelle ; la déviation en place depuis des mois est connue des habitués. */
function noveltyOf(alert: RankedAlert, nowMs: number) {
	const start = startOf(alert);
	if (start === undefined) return 1;

	const age = nowMs - start;
	if (age <= DAY_MS) return 1.25;
	if (age <= 7 * DAY_MS) return 1.1;
	if (age <= 30 * DAY_MS) return 1;
	if (age <= 180 * DAY_MS) return 0.85;
	return 0.7;
}

/**
 * Pertinence d'une alerte pour qui consulte une course, une ligne ou un arrêt : gravité × portée ×
 * imminence × nouveauté. Elle évolue par paliers et non en continu, car elle est servie au client :
 * chaque changement renvoie toute la liste aux abonnés du temps réel.
 */
export function relevanceOf(alert: RankedAlert, scopes: Iterable<AlertScope>, nowMs: number) {
	const time = imminenceOf(alert, nowMs) * noveltyOf(alert, nowMs);
	const target = Math.max(...Array.from(scopes, (scope) => gravityOf(alert, scope) * SCOPE_WEIGHT[scope]));
	return Math.round(target * time);
}

/** Les plus pertinentes d'abord ; à égalité, les plus récentes. */
export function compareByRelevance(a: RankedAlert & { relevance: number }, b: RankedAlert & { relevance: number }) {
	return b.relevance - a.relevance || (startOf(b) ?? 0) - (startOf(a) ?? 0);
}
