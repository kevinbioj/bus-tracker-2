import { keepPreviousData, useQuery, useSuspenseQuery } from "@tanstack/react-query";
import { Link, useSearch } from "@tanstack/react-router";
import dayjs from "dayjs";
import { useState } from "react";

import { GetLineQuery } from "~/api/lines";
import { GetNetworkQuery, type NetworkActivityLevel } from "~/api/networks";
import { GetVehicleDayQuery, GetVehicleQuery, type JourneyActivitySummary } from "~/api/vehicles";
import * as m from "~/paraglide/messages";
import { type DayLinkProps, DayStrip } from "~/routes/_app/data/-components/day-strip";
import { ActivityCard } from "~/routes/_app/data/-components/vehicles/activity-card";
import { JourneyActivityCard } from "~/routes/_app/data/-components/vehicles/journey-activity-card";
import { JourneyCallsDialog } from "~/routes/_app/data/-components/vehicles/journey-calls-dialog";
import { formatJourneyTime } from "~/routes/_app/data/-components/vehicles/journey-route";

function VehicleDayLink({ date, ...props }: DayLinkProps) {
	return <Link from="/data/vehicles/$vehicleId" search={(prev) => ({ ...prev, date })} to="." {...props} />;
}

type VehicleDayActivitiesProps = {
	vehicleId: number;
	activityLevel: Exclude<NetworkActivityLevel, "LINE">;
};

type JourneyGroup = {
	voitureNumber: string | null;
	lineId: number;
	journeys: JourneyActivitySummary[];
};

function groupConsecutiveJourneys(journeys: JourneyActivitySummary[]) {
	const groups: JourneyGroup[] = [];
	for (const journey of journeys) {
		const last = groups.at(-1);
		const sameGroup =
			last !== undefined &&
			(journey.voitureNumber !== null
				? journey.voitureNumber === last.voitureNumber
				: last.voitureNumber === null && journey.lineId === last.lineId);
		if (sameGroup) last.journeys.push(journey);
		else groups.push({ voitureNumber: journey.voitureNumber, lineId: journey.lineId, journeys: [journey] });
	}
	return groups;
}

function JourneyGroupHeader({ group, timezone }: Readonly<{ group: JourneyGroup; timezone: string }>) {
	const { data: line } = useQuery({ ...GetLineQuery(group.lineId), enabled: group.voitureNumber === null });
	const latest = group.journeys[0]!;
	const earliest = group.journeys.at(-1)!;

	return (
		<div className="flex min-w-0 items-baseline gap-1.5 px-0.5 text-xs leading-tight text-muted-foreground">
			<span className="text-[13px] font-bold whitespace-nowrap text-foreground">
				{group.voitureNumber !== null
					? m.journey_activity_group_voiture({ number: group.voitureNumber })
					: line
						? m.network_lines_label({ lineNumber: line.number })
						: null}
			</span>
			<span className="whitespace-nowrap tabular-nums">
				{formatJourneyTime(earliest.origin.aimedTime ?? earliest.startedAt, timezone)} →{" "}
				{formatJourneyTime(latest.terminus.aimedTime ?? latest.updatedAt, timezone)}
			</span>
			<span className="ml-auto whitespace-nowrap">
				{m.journey_activity_group_count({ count: group.journeys.length })}
			</span>
		</div>
	);
}

export function VehicleDayActivities({ vehicleId, activityLevel }: Readonly<VehicleDayActivitiesProps>) {
	const { date } = useSearch({ from: "/_app/data/vehicles/$vehicleId" });
	const [openedJourneyId, setOpenedJourneyId] = useState<number>();

	const { data: vehicle } = useSuspenseQuery(GetVehicleQuery(vehicleId));
	const { data: network } = useSuspenseQuery(GetNetworkQuery(vehicle.networkId));
	const { data: day } = useQuery({ ...GetVehicleDayQuery(vehicleId, date), placeholderData: keepPreviousData });

	if (vehicle.activeMonths.length === 0) {
		return <p className="mt-3 flex-1 text-center text-muted-foreground text-xl">{m.vehicle_no_activity()}</p>;
	}

	if (day === undefined) return <div className="flex-1" />;

	return (
		<div className="flex-1 min-w-0">
			<h2 className="sr-only">{m.vehicle_day_title({ date: dayjs(day.date).format("dddd D MMMM YYYY") })}</h2>
			<DayStrip
				activeDays={day.activeDays}
				activeMonths={vehicle.activeMonths}
				DayLink={VehicleDayLink}
				selectedDate={day.date}
				sticky
			/>
			{day.journeys.length > 0 ? (
				<div className="grid grid-cols-[minmax(0,1fr)] gap-3.5">
					{groupConsecutiveJourneys(day.journeys).map((group) => (
						<section className="grid min-w-0 grid-cols-[minmax(0,1fr)] gap-1" key={group.journeys[0]!.id}>
							<JourneyGroupHeader group={group} timezone={network.timezone} />
							<ul className="grid grid-cols-[minmax(0,1fr)] gap-1">
								{group.journeys.map((journey) => (
									<li className="min-w-0" key={journey.id}>
										<JourneyActivityCard
											day={day.date}
											journey={journey}
											onOpenCalls={activityLevel === "JOURNEY_CALLS" ? setOpenedJourneyId : undefined}
										/>
									</li>
								))}
							</ul>
						</section>
					))}
				</div>
			) : day.lineActivities.length > 0 ? (
				<ul className="flex flex-col gap-2">
					{day.lineActivities.map((activity) => (
						<li key={`${activity.lineId}_${activity.startedAt}`}>
							<ActivityCard activity={{ type: "LINE_ACTIVITY", ...activity }} day={day.date} />
						</li>
					))}
				</ul>
			) : (
				<p className="mt-3 text-center text-muted-foreground">{m.vehicle_day_empty()}</p>
			)}
			<JourneyCallsDialog journeyActivityId={openedJourneyId} onClose={() => setOpenedJourneyId(undefined)} />
		</div>
	);
}
