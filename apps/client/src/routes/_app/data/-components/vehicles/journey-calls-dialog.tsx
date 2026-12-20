import { useQuery } from "@tanstack/react-query";
import clsx from "clsx";
import dayjs from "dayjs";
import { ArrowRight, EyeIcon, XIcon } from "lucide-react";
import { useMediaQuery } from "usehooks-ts";

import { GetLineQuery, type Line } from "~/api/lines";
import { GetNetworkQuery } from "~/api/networks";
import { GetJourneyActivityQuery, type JourneyActivity, type JourneyActivityCall } from "~/api/vehicles";
import { Button } from "~/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogHeader, DialogTitle } from "~/components/ui/dialog";
import { Drawer, DrawerContent, DrawerHeader, DrawerTitle } from "~/components/ui/drawer";
import { Skeleton } from "~/components/ui/skeleton";
import * as m from "~/paraglide/messages";
import { activityLineStyle } from "~/routes/_app/data/-components/vehicles/activity-line-badge";
import {
	formatJourneyAccessibleLabel,
	formatJourneyTime,
	JourneyMeta,
	JourneyRoute,
} from "~/routes/_app/data/-components/vehicles/journey-route";
import { dayjsTz } from "~/utils/timezone";

type JourneyCallsDialogProps = {
	journeyActivityId: number | undefined;
	onClose: () => void;
};

export function JourneyCallsDialog({ journeyActivityId, onClose }: Readonly<JourneyCallsDialogProps>) {
	const isDesktop = useMediaQuery("(min-width: 640px)");
	const open = journeyActivityId !== undefined;

	const { data: journey } = useQuery({
		...GetJourneyActivityQuery(journeyActivityId ?? 0),
		enabled: open,
	});
	const { data: line } = useQuery(GetLineQuery(journey?.lineId));
	const { data: network } = useQuery(GetNetworkQuery(line?.networkId, true));

	const shownJourney = journey?.id === journeyActivityId ? journey : undefined;
	const headerStyle = activityLineStyle(line);
	const title = shownJourney ? (
		<JourneyCallsTitle journey={shownJourney} line={line} timezone={network?.timezone} />
	) : (
		<Skeleton className="h-13 w-full bg-current/15" />
	);
	const seen = shownJourney ? <JourneySeen journey={shownJourney} timezone={network?.timezone} /> : null;
	const body = shownJourney ? <JourneyCallsBody journey={shownJourney} timezone={network?.timezone} /> : null;

	const onOpenChange = (nextOpen: boolean) => {
		if (!nextOpen) onClose();
	};

	if (isDesktop) {
		return (
			<Dialog onOpenChange={onOpenChange} open={open}>
				<DialogContent
					aria-describedby={undefined}
					className="max-h-[90dvh] grid-rows-[auto_auto_minmax(0,1fr)] gap-0 overflow-hidden p-0"
					showCloseButton={false}
				>
					<DialogHeader className="flex-row items-start gap-2 rounded-t-xl px-4 py-3" style={headerStyle}>
						<DialogTitle className="min-w-0 flex-1 font-normal leading-normal" render={<div />}>
							{title}
						</DialogTitle>
						<DialogClose
							render={
								<Button
									className="-mr-2 shrink-0 text-current hover:bg-current/10 hover:text-current"
									size="icon-sm"
									variant="ghost"
								/>
							}
						>
							<XIcon />
							<span className="sr-only">{m.common_close()}</span>
						</DialogClose>
					</DialogHeader>
					<div className="px-4 pt-3 empty:hidden">{seen}</div>
					<div className="overflow-y-auto overscroll-contain px-4 pb-6 mask-[linear-gradient(to_bottom,black_calc(100%-1.5rem),transparent)]">
						{body}
					</div>
				</DialogContent>
			</Dialog>
		);
	}

	return (
		<Drawer onOpenChange={onOpenChange} open={open}>
			<DrawerContent aria-describedby={undefined} style={headerStyle}>
				<DrawerHeader className="min-w-0 px-4 pt-2 pb-3">
					<DrawerTitle className="font-normal text-inherit" render={<div />}>
						{title}
					</DrawerTitle>
				</DrawerHeader>
				<div className="-mb-[env(safe-area-inset-bottom)] flex min-h-0 flex-1 flex-col bg-popover pb-[env(safe-area-inset-bottom)] text-popover-foreground">
					<div className="px-4 pt-3 empty:hidden">{seen}</div>
					<div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-4 pb-6 mask-[linear-gradient(to_bottom,black_calc(100%-1.5rem),transparent)]">
						{body}
					</div>
				</div>
			</DrawerContent>
		</Drawer>
	);
}

type JourneyCallsTitleProps = {
	journey: JourneyActivity;
	line?: Line;
	timezone?: string;
};

function JourneyCallsTitle({ journey, line, timezone }: Readonly<JourneyCallsTitleProps>) {
	return (
		<div className="flex min-w-0 flex-col gap-2">
			<span className="sr-only">{formatJourneyAccessibleLabel(journey, line, timezone)}</span>
			<JourneyRoute
				aria-hidden
				className="text-base"
				journey={journey}
				line={line}
				lineNumberClassName="min-w-13 text-2xl"
				pictoClassName="h-13 max-w-24"
				timeClassName="text-xl"
				timezone={timezone}
			/>
			<JourneyMeta aria-hidden className="text-xs opacity-80" journey={journey} showTripLabel />
		</div>
	);
}

function JourneySeen({ journey, timezone }: Readonly<{ journey: JourneyActivity; timezone?: string }>) {
	return (
		<p aria-hidden="true" className="flex items-center justify-center gap-2 rounded-md bg-muted px-3 py-1.5 text-sm">
			<EyeIcon className="size-4 text-muted-foreground" />
			<span className="text-muted-foreground">{m.journey_activity_seen_label()}</span>
			<span className="flex items-center gap-1.5 font-bold tabular-nums">
				{formatJourneyTime(journey.startedAt, timezone)}
				<ArrowRight className="size-3.5" strokeWidth={2.4} />
				{journey.ongoing ? "…" : formatJourneyTime(journey.updatedAt, timezone)}
			</span>
		</p>
	);
}

function JourneyCallsBody({ journey, timezone }: Readonly<{ journey: JourneyActivity; timezone?: string }>) {
	if (journey.calls.length === 0) {
		return <p className="pt-3 text-center text-muted-foreground">{m.journey_activity_no_calls()}</p>;
	}

	return (
		<ol className="grid grid-cols-[auto_auto_minmax(0,1fr)] gap-x-3 text-sm">
			<li
				aria-hidden="true"
				className="sticky top-0 z-10 col-span-3 grid grid-cols-subgrid border-b bg-popover pt-3 pb-1 text-xs text-muted-foreground"
			>
				<span>{m.journey_activity_column_aimed()}</span>
				<span>{m.journey_activity_column_real()}</span>
				<span>{m.journey_activity_column_stop()}</span>
			</li>
			{journey.calls.map((call) => (
				<JourneyCallRow call={call} key={call.order} timezone={timezone} />
			))}
		</ol>
	);
}

function formatCallAccessibleLabel(call: JourneyActivityCall, timezone?: string) {
	const stop = call.stopName;
	const aimed = dayjsTz(call.aimedTime, timezone).format("HH:mm");
	if (call.callStatus === "SKIPPED") return m.journey_activity_call_skipped_label({ stop, aimed });
	if (call.realTimeStatus === "OBSERVED" && call.realTime !== null) {
		const real = dayjsTz(call.realTime, timezone).format("HH:mm");
		return m.journey_activity_call_observed_label({ stop, aimed, real });
	}
	return m.journey_activity_call_no_data_label({ stop, aimed });
}

function JourneyCallRow({ call, timezone }: Readonly<{ call: JourneyActivityCall; timezone?: string }>) {
	return (
		<li className="col-span-3 grid grid-cols-subgrid items-baseline border-b border-border/60 py-1.5 last:border-b-0">
			<span className="sr-only">{formatCallAccessibleLabel(call, timezone)}</span>
			<span aria-hidden="true" className="tabular-nums">
				{dayjsTz(call.aimedTime, timezone).format("HH:mm")}
			</span>
			<RealTime call={call} timezone={timezone} />
			<span aria-hidden="true" className="min-w-0">
				<span className="block wrap-break-word">{call.stopName}</span>
				<span className="block truncate font-mono text-[11px] text-muted-foreground/80" title={call.stopId}>
					{call.stopId}
				</span>
			</span>
		</li>
	);
}

function RealTime({ call, timezone }: Readonly<{ call: JourneyActivityCall; timezone?: string }>) {
	if (call.callStatus === "SKIPPED") {
		return (
			<span aria-hidden="true" className="font-bold text-red-600 dark:text-red-500" title={m.stop_call_skipped()}>
				{m.journey_activity_skipped()}
			</span>
		);
	}

	if (call.realTimeStatus !== "OBSERVED" || call.realTime === null) {
		const unknown = call.realTimeStatus === "UNKNOWN";
		const label = unknown ? m.journey_activity_real_unknown() : m.journey_activity_real_pending();
		return (
			<span aria-hidden="true" className="font-bold text-muted-foreground" title={label}>
				{unknown ? "?" : "—"}
			</span>
		);
	}

	const delay = Math.round(dayjs(call.realTime).diff(call.aimedTime, "minutes", true));
	const label =
		delay > 0
			? m.stop_call_delay({ count: delay })
			: delay < 0
				? m.stop_call_early({ count: Math.abs(delay) })
				: m.stop_call_on_time();

	return (
		<span
			aria-hidden="true"
			className={clsx(
				"flex flex-col items-end justify-self-start font-bold tabular-nums",
				delay > 0
					? "text-orange-600 dark:text-orange-500"
					: delay < 0
						? "text-red-600 dark:text-red-500"
						: "text-green-700 dark:text-green-500",
			)}
			title={label}
		>
			{dayjsTz(call.realTime, timezone).format("HH:mm")}
			{delay !== 0 && (
				<span className="text-[11px] leading-tight font-normal">
					{delay > 0 ? `+${delay}'` : `−${Math.abs(delay)}'`}
				</span>
			)}
		</span>
	);
}
