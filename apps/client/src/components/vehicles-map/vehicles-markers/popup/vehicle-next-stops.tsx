import { type CallOnDemand, getCallOnDemand, type VehicleJourneyCall } from "@bus-tracker/contracts";
import { clsx } from "clsx";
import dayjs from "dayjs";
import { ArrowDownRight, ArrowUpRight, Rss } from "lucide-react";
import { memo } from "react";
import { match, P } from "ts-pattern";

import { CustomTooltip } from "~/components/custom-tooltip";
import { formatCountdown, formatLocalTime } from "~/components/vehicles-map/call-time-format";
import { type NextCallsDisplayMode, useNextCallsDisplayMode } from "~/components/vehicles-map/next-calls-display-mode";
import { useDebouncedMemo } from "~/hooks/use-debounced-memo";
import { OnDemandIcon, onDemandLabels } from "~/icons/on-demand";
import * as m from "~/paraglide/messages";

type NextStopsProps = {
	calls: VehicleJourneyCall[];
	/** Course absente du GTFS statique : ses arrêts n'ont pas d'horaire théorique de référence. */
	addedJourney?: boolean;
	tooltipId?: string;
};

type NextStopRowProps = CallRow & {
	call: VehicleJourneyCall;
	addedJourney: boolean;
	displayMode: NextCallsDisplayMode;
	onDemand?: CallOnDemand;
};

type CallTime = Pick<CallRow, "aimed" | "expected">;

type CallRow = {
	aimed: string;
	expected?: string;
	label: string;
	/** Temps d'arrêt, ou départ attendu d'un véhicule à quai. */
	note?: string;
};

const effectiveTime = ({ aimed, expected }: CallTime) => expected ?? aimed;

/** Heure de départ — au terminus, le contrat y place celle d'arrivée. */
const getDeparture = (call: VehicleJourneyCall): CallTime => ({ aimed: call.aimedTime, expected: call.expectedTime });

/** Heure d'arrivée, si elle précède le départ : le contrat ne la publie que lorsqu'elle en diffère. */
function getArrival(call: VehicleJourneyCall): CallTime | undefined {
	if (call.aimedArrivalTime === undefined) return undefined;
	// L'arrivée n'est exploitable qu'au même niveau que le départ (théorique ou temps réel) : opposer
	// une arrivée théorique à un départ temps réel décalerait la bascule vers « à quai ».
	if ((call.expectedArrivalTime !== undefined) !== (call.expectedTime !== undefined)) return undefined;

	const arrival = { aimed: call.aimedArrivalTime, expected: call.expectedArrivalTime };
	return dayjs(effectiveTime(arrival)).isBefore(effectiveTime(getDeparture(call))) ? arrival : undefined;
}

/** L'horaire théorique y prévoit un arrêt. Une arrivée qui ne diffère du départ qu'en temps réel n'est qu'une avance. */
const hasPlannedDwell = (call: VehicleJourneyCall) =>
	call.aimedArrivalTime !== undefined && !dayjs(call.aimedArrivalTime).isSame(call.aimedTime);

function formatCallLabel(
	call: VehicleJourneyCall,
	time: CallTime,
	displayMode: NextCallsDisplayMode,
	now: dayjs.Dayjs,
) {
	if (displayMode === "absolute") return formatLocalTime(effectiveTime(time));
	if (call.callStatus === "SKIPPED") return m.stop_call_cancelled();

	const minutes = dayjs(effectiveTime(time)).diff(now, "minutes");
	return minutes < 1 ? m.stop_call_imminent() : formatCountdown(minutes);
}

function formatCallNote(call: VehicleJourneyCall, arrival: CallTime | undefined, isCurrent: boolean, now: dayjs.Dayjs) {
	if (arrival === undefined || call.callStatus === "SKIPPED") return undefined;
	const departure = dayjs(effectiveTime(getDeparture(call)));

	if (now.isBefore(effectiveTime(arrival))) {
		if (!hasPlannedDwell(call)) return undefined;
		const minutes = departure.diff(effectiveTime(arrival), "minutes");
		return minutes < 1 ? undefined : m.stop_call_dwell({ count: minutes });
	}

	if (!isCurrent || now.isAfter(departure)) return undefined;
	if (!hasPlannedDwell(call)) return m.stop_call_dwelling();
	const minutes = departure.diff(now, "minutes");
	return minutes < 1 ? m.stop_call_dwelling_imminent() : m.stop_call_dwelling_departure({ count: minutes });
}

/**
 * Le départ fait foi : arriver avant son heure de départ n'est pas une avance. Là où l'horaire théorique prévoit un
 * arrêt, c'est d'abord l'arrivée qu'on attend ; le départ ne prend le relais qu'une fois le véhicule à quai.
 */
function toCallRow(
	call: VehicleJourneyCall,
	isCurrent: boolean,
	displayMode: NextCallsDisplayMode,
	now: dayjs.Dayjs,
): CallRow {
	const arrival = getArrival(call);
	const showsArrival = arrival !== undefined && hasPlannedDwell(call) && now.isBefore(effectiveTime(arrival));
	const time = showsArrival ? arrival : getDeparture(call);
	return {
		...time,
		label: formatCallLabel(call, time, displayMode, now),
		note: formatCallNote(call, arrival, isCurrent, now),
	};
}

// Le détail de la course est rafraîchi en boucle, mais le partage structurel de React Query garde
// la référence d'un arrêt inchangé : mémoïser la ligne limite le rendu aux arrêts qui ont bougé.
const NextStopRow = memo(function NextStopRow({
	call,
	addedJourney,
	displayMode,
	aimed,
	expected,
	label,
	note,
	onDemand,
}: Readonly<NextStopRowProps>) {
	// Une course que le GTFS ne connaît pas n'a aucun horaire théorique : ses arrêts ne sont pas des
	// dessertes supplémentaires — toute la course l'est — et leur heure, purement temps réel, ne peut
	// être ni en avance ni en retard sur quoi que ce soit. Un arrêt sauté reste signalé comme tel.
	const realtimeOnly = addedJourney && call.callStatus !== "SKIPPED";

	const accentColor = realtimeOnly
		? "text-green-700 dark:text-green-500"
		: match([call.callStatus, expected])
				.with(["SKIPPED", P.any], () => "text-red-700 dark:text-red-500")
				.with(["SCHEDULED", P.string], () => "text-green-700 dark:text-green-500")
				.with(["UNSCHEDULED", P.any], () => "text-yellow-700 dark:text-yellow-500")
				.otherwise(() => null);

	// Un arrêt supprimé ou ajouté se qualifie de lui-même, heure temps réel ou pas : c'est le statut
	// qui porte l'information, et le producteur n'est pas tenu d'accompagner l'un ou l'autre d'un horaire.
	const hasStatusInfo = expected !== undefined || call.callStatus !== "SCHEDULED";

	const tooltipProps = realtimeOnly
		? ({
				className: "bg-green-600 dark:bg-green-700 font-bold text-white",
				content: m.stop_call_realtime(),
			} as const)
		: hasStatusInfo
			? match([call.callStatus, dayjs(expected ?? aimed).diff(aimed, "minutes")])
					.with(
						["SKIPPED", P.any],
						() =>
							({
								className: "bg-red-600 dark:bg-red-700 font-bold text-white",
								content: m.stop_call_skipped(),
							}) as const,
					)
					.with(
						["UNSCHEDULED", P.any],
						() =>
							({
								className: "bg-yellow-700 dark:bg-yellow-500 font-bold text-white dark:text-black",
								content: m.stop_call_extra(),
							}) as const,
					)
					.with(
						["SCHEDULED", P.number.positive()],
						([, delay]) =>
							({
								className: "bg-orange-600 dark:bg-orange-700 font-bold text-white",
								content: m.stop_call_delay({ count: delay }),
							}) as const,
					)
					.with(
						["SCHEDULED", P.number.negative()],
						([, delay]) =>
							({
								className: "bg-red-600 dark:bg-red-700 font-bold text-white",
								content: m.stop_call_early({ count: Math.abs(delay) }),
							}) as const,
					)
					.otherwise(
						() =>
							({
								className: "bg-green-600 dark:bg-green-700 font-bold text-white",
								content: m.stop_call_on_time(),
							}) as const,
					)
			: null;

	// Un arrêt ajouté ou supprimé se qualifie par sa couleur : l'icône ne dit que si l'arrêt porte une
	// heure temps réel.
	const showRealtimeIcon = call.expectedTime !== undefined;

	const noPickup = call.flags?.includes("NO_PICKUP") ?? false;
	const noDropOff = call.flags?.includes("NO_DROP_OFF") ?? false;
	const pickupOnly = noDropOff && !noPickup;
	const dropOffOnly = noPickup && !noDropOff;

	const hasExtra = pickupOnly || dropOffOnly || onDemand !== undefined || call.platformName !== undefined;

	const children = (
		<div className={clsx("flex font-bold ml-2", accentColor)}>
			{showRealtimeIcon ? <Rss className={clsx("-rotate-90 mr-[0.5px]", accentColor)} size={8} /> : null}
			<span
				className={clsx(
					"select-none whitespace-nowrap hover:cursor-default",
					call.callStatus === "SKIPPED" && displayMode === "absolute" && "line-through",
				)}
			>
				{label}
			</span>
		</div>
	);

	return (
		<li>
			<span className="sr-only">
				{[
					call.stopName,
					label,
					note,
					tooltipProps?.content,
					call.platformName !== undefined ? m.stop_call_platform({ platform: call.platformName }) : undefined,
					pickupOnly ? m.stop_call_pickup_only() : undefined,
					dropOffOnly ? m.stop_call_drop_off_only() : undefined,
					onDemand !== undefined ? onDemandLabels[onDemand]() : undefined,
				]
					.filter(Boolean)
					.join(", ")}
			</span>
			<div className="flex gap-1">
				<div
					aria-hidden="true"
					className={clsx("font-bold overflow-hidden text-ellipsis whitespace-nowrap", !hasExtra && "flex-1")}
					title={call.stopName}
				>
					{call.stopName}
				</div>
				{hasExtra && (
					// Quai et pictogramme restent sur une ligne : c'est le nom de l'arrêt qui cède la place.
					<div aria-hidden="true" className="flex-1 whitespace-nowrap">
						{call.platformName !== undefined && (
							<span className="inline-block ml-px bg-foreground/80 dark:bg-foreground text-background font-bold px-1 min-w-4 text-center rounded-xs">
								{call.platformName}
							</span>
						)}
						{pickupOnly && (
							<span title={m.stop_call_pickup_only_title()}>
								<ArrowUpRight className="inline size-4 text-slate-500 dark:text-slate-400" />
							</span>
						)}
						{dropOffOnly && (
							<span title={m.stop_call_drop_off_only_title()}>
								<ArrowDownRight className="inline size-4 text-slate-500 dark:text-slate-400" />
							</span>
						)}
						{onDemand !== undefined && (
							<span title={onDemandLabels[onDemand]()}>
								<OnDemandIcon className="inline ml-0.5 size-3.5 text-slate-500 dark:text-slate-400" kind={onDemand} />
							</span>
						)}
					</div>
				)}
				<div aria-hidden="true" className="flex">
					{tooltipProps ? (
						<CustomTooltip {...tooltipProps} place="left" spacing={8}>
							{children}
						</CustomTooltip>
					) : (
						children
					)}
				</div>
			</div>
			{note !== undefined && (
				<div aria-hidden="true" className="text-xs text-muted-foreground">
					{note}
				</div>
			)}
		</li>
	);
});

export const VehicleNextStops = memo(function VehicleNextStops({
	calls,
	addedJourney = false,
}: Readonly<NextStopsProps>) {
	const [nextCallsDisplayMode] = useNextCallsDisplayMode();

	const rows = useDebouncedMemo(
		() => {
			const now = dayjs();

			return calls.map((call, index) => toCallRow(call, index === 0, nextCallsDisplayMode, now));
		},
		// Un stationnement dure souvent moins d'une minute : la bascule vers « à quai »
		// doit suivre le rythme de rafraîchissement de la course elle-même.
		5_000,
		[calls, nextCallsDisplayMode],
	);

	if (calls.length === 0) return null;
	return (
		<div className="-my-0.5">
			<ul className="flex max-h-24 flex-col gap-1 overflow-y-auto overscroll-contain py-0.5 px-1.5">
				{calls.map((call, index) => (
					<NextStopRow
						addedJourney={addedJourney}
						call={call}
						displayMode={nextCallsDisplayMode}
						key={call.stopOrder}
						{...(rows[index] ?? { aimed: call.aimedTime, expected: call.expectedTime, label: "" })}
						onDemand={index === calls.length - 1 ? undefined : getCallOnDemand(call.flags)}
					/>
				))}
			</ul>
		</div>
	);
});
