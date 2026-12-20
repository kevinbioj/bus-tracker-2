import { EyeIcon } from "lucide-react";

import type { Line } from "~/api/lines";
import type { JourneyActivitySummary } from "~/api/vehicles";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";
import { dayjsTz } from "~/utils/timezone";

type JourneyRouteProps = {
	journey: JourneyActivitySummary;
	line?: Pick<Line, "number" | "cartridgeHref">;
	pictoClassName?: string;
	lineNumberClassName?: string;
	timezone?: string;
	showSeen?: boolean;
	showDirection?: boolean;
	className?: string;
	timeClassName?: string;
	"aria-hidden"?: boolean;
};

export const formatJourneyTime = (value: string | null, timezone?: string) =>
	value ? dayjsTz(value, timezone).format("HH:mm") : "--:--";

function formatJourneyDirection(journey: Pick<JourneyActivitySummary, "direction">) {
	if (journey.direction === null) return;
	return journey.direction === "OUTBOUND"
		? m.journey_activity_direction_outbound()
		: m.journey_activity_direction_inbound();
}

export function formatJourneyAccessibleLabel(
	journey: JourneyActivitySummary,
	line?: Pick<Line, "number">,
	timezone?: string,
) {
	const start = formatJourneyTime(journey.startedAt, timezone);
	return [
		line ? m.network_lines_label({ lineNumber: line.number }) : undefined,
		journey.direction === null
			? undefined
			: journey.direction === "OUTBOUND"
				? m.journey_activity_direction_outbound_label()
				: m.journey_activity_direction_inbound_label(),
		m.journey_activity_label({
			origin: journey.origin.name ?? m.journey_activity_unknown_stop(),
			departure: formatJourneyTime(journey.origin.aimedTime, timezone),
			terminus: journey.terminus.name ?? m.journey_activity_unknown_stop(),
			arrival: formatJourneyTime(journey.terminus.aimedTime, timezone),
		}),
		journey.ongoing
			? m.journey_activity_observed_since({ start })
			: m.journey_activity_observed_range({ start, end: formatJourneyTime(journey.updatedAt, timezone) }),
		m.journey_activity_trip_number({ tripId: journey.tripId }),
		journey.voitureNumber === null ? undefined : m.journey_activity_voiture({ number: journey.voitureNumber }),
	]
		.filter(Boolean)
		.join(", ");
}

function formatJourneySeen(journey: JourneyActivitySummary, timezone?: string) {
	const start = formatJourneyTime(journey.startedAt, timezone);
	return journey.ongoing
		? m.journey_activity_seen_since({ start })
		: m.journey_activity_seen_range({ start, end: formatJourneyTime(journey.updatedAt, timezone) });
}

export function JourneyRoute({
	journey,
	line,
	timezone,
	showSeen = false,
	showDirection = false,
	pictoClassName,
	lineNumberClassName,
	className,
	timeClassName,
	"aria-hidden": ariaHidden,
}: Readonly<JourneyRouteProps>) {
	const timeClass = cn("text-base font-bold tabular-nums", timeClassName);
	const direction = formatJourneyDirection(journey);

	return (
		<span
			aria-hidden={ariaHidden}
			className={cn(
				"grid w-full min-w-0 grid-cols-[auto_auto_minmax(0,1fr)] items-baseline gap-x-2 gap-y-0.5 text-sm leading-tight",
				className,
			)}
		>
			<span className="row-span-2 flex items-center self-center">
				{line?.cartridgeHref ? (
					<img
						alt={m.network_lines_label({ lineNumber: line.number })}
						className={cn("h-10 w-auto max-w-20 shrink-0 object-contain", pictoClassName)}
						src={line.cartridgeHref}
					/>
				) : (
					<span
						className={cn(
							"mr-1.5 flex min-w-10 items-center justify-center text-2xl leading-none font-bold whitespace-nowrap",
							lineNumberClassName,
						)}
					>
						{line?.number}
					</span>
				)}
			</span>
			<span className={timeClass}>{formatJourneyTime(journey.origin.aimedTime, timezone)}</span>
			<span className="wrap-break-word">{journey.origin.name ?? m.journey_activity_unknown_stop()}</span>
			<span className={timeClass}>{formatJourneyTime(journey.terminus.aimedTime, timezone)}</span>
			<span className="wrap-break-word">{journey.terminus.name ?? m.journey_activity_unknown_stop()}</span>
			{showSeen && (
				<span className="col-span-2 col-start-2 flex items-center gap-1 pt-0.5 text-xs opacity-80">
					<EyeIcon aria-hidden="true" className="size-3.5 shrink-0" />
					{formatJourneySeen(journey, timezone)}
				</span>
			)}
			{showDirection && direction !== undefined && (
				<span
					className={cn(
						"col-start-1 row-start-3 self-center justify-self-center pt-0.5 text-xs whitespace-nowrap opacity-80",
						!line?.cartridgeHref && "mr-1.5",
					)}
				>
					{direction}
				</span>
			)}
		</span>
	);
}

type JourneyMetaProps = {
	journey: JourneyActivitySummary;
	className?: string;
	showTripLabel?: boolean;
	"aria-hidden"?: boolean;
};

export function JourneyMeta({
	journey,
	className,
	showTripLabel = false,
	"aria-hidden": ariaHidden,
}: Readonly<JourneyMetaProps>) {
	return (
		<span
			aria-hidden={ariaHidden}
			className={cn("flex min-w-0 items-center gap-1.5 text-[11px] leading-tight", className)}
		>
			<span className="truncate">
				{showTripLabel ? (
					<>
						{m.journey_activity_trip_label()} <span className="font-mono">{journey.tripId}</span>
					</>
				) : (
					<span className="font-mono">{journey.tripId}</span>
				)}
			</span>
			{journey.direction !== null && (
				<>
					<span aria-hidden="true">·</span>
					<span className="whitespace-nowrap">
						{journey.direction === "OUTBOUND"
							? m.journey_activity_direction_outbound_meta()
							: m.journey_activity_direction_inbound_meta()}
					</span>
				</>
			)}
			{journey.voitureNumber !== null && (
				<>
					<span aria-hidden="true">·</span>
					<span className="whitespace-nowrap">{m.journey_activity_voiture({ number: journey.voitureNumber })}</span>
				</>
			)}
		</span>
	);
}
