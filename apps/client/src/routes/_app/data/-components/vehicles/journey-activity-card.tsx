import { useQuery } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";

import { GetLineQuery } from "~/api/lines";
import { GetNetworkQuery } from "~/api/networks";
import type { JourneyActivitySummary } from "~/api/vehicles";
import * as m from "~/paraglide/messages";
import { activityLineStyle } from "~/routes/_app/data/-components/vehicles/activity-line-badge";
import {
	formatJourneySeen,
	formatJourneyTime,
	JourneyRoute,
} from "~/routes/_app/data/-components/vehicles/journey-route";

type JourneyActivityCardProps = {
	journey: JourneyActivitySummary;
	day: string;
	onOpenCalls?: (journeyActivityId: number) => void;
};

const cardClassName =
	"flex w-full min-w-0 flex-col gap-0.5 overflow-hidden rounded-md border border-border px-2.5 py-1.5 text-left";
const interactiveClassName = "transition-all hover:brightness-90 active:not-aria-[haspopup]:translate-y-px";

export function JourneyActivityCard({ journey, day, onOpenCalls }: Readonly<JourneyActivityCardProps>) {
	const { data: line } = useQuery(GetLineQuery(journey.lineId));
	const { data: network } = useQuery(GetNetworkQuery(line?.networkId, true));

	const accessibleLabel = [
		line ? m.network_lines_label({ lineNumber: line.number }) : undefined,
		m.journey_activity_label({
			tripId: journey.tripId,
			origin: journey.origin.name ?? m.journey_activity_unknown_stop(),
			departure: formatJourneyTime(journey.origin.aimedTime, network?.timezone),
			terminus: journey.terminus.name ?? m.journey_activity_unknown_stop(),
			arrival: formatJourneyTime(journey.terminus.aimedTime, network?.timezone),
		}),
		formatJourneySeen(journey, network?.timezone),
	]
		.filter(Boolean)
		.join(", ");

	const cardContent = (
		<>
			<span className="sr-only">{accessibleLabel}</span>
			<JourneyRoute aria-hidden journey={journey} line={line} showSeen timezone={network?.timezone} />
		</>
	);

	const style = activityLineStyle(line);

	if (onOpenCalls !== undefined && journey.hasCalls) {
		return (
			<button
				aria-haspopup="dialog"
				className={`${cardClassName} ${interactiveClassName} cursor-pointer`}
				onClick={() => onOpenCalls(journey.id)}
				style={style}
				type="button"
			>
				{cardContent}
			</button>
		);
	}

	if (line) {
		return (
			<Link
				className={`${cardClassName} ${interactiveClassName}`}
				params={{ lineId: String(line.id) }}
				search={{ date: day }}
				style={style}
				to="/data/lines/$lineId"
			>
				{cardContent}
			</Link>
		);
	}

	return (
		<div className={cardClassName} style={style}>
			{cardContent}
		</div>
	);
}
