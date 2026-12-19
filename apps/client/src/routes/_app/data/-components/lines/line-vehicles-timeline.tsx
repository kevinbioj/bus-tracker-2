import { useSuspenseQuery } from "@tanstack/react-query";
import { Link, useNavigate } from "@tanstack/react-router";
import dayjs, { type Dayjs } from "dayjs";
import { Activity, useEffect, useEffectEvent, useMemo, useRef, useState } from "react";
import { DataSet } from "vis-data";
import {
	type DataGroupCollectionType,
	type DataItemCollectionType,
	Timeline,
	type TimelineOptions,
} from "vis-timeline/standalone";

import { GetLineQuery, GetLineVehicleAssignmentsQuery } from "~/api/lines";

import { GetNetworkQuery } from "~/api/networks";
import { useJourneyActivitiesFeature } from "~/hooks/use-journey-activities-feature";
import * as m from "~/paraglide/messages";
import { getLocale } from "~/paraglide/runtime";
import { JourneyCallsDialog } from "~/routes/_app/data/-components/vehicles/journey-calls-dialog";
import { dayjsTz, resolveTimezone } from "~/utils/timezone";

type LineVehiclesTimelineProps = {
	lineId: number;
	date: string;
};

const numberSort = (aNumber: string, bNumber: string) => {
	const numberifiedA = Number.parseInt(aNumber, 10);
	const numberifiedB = Number.parseInt(bNumber, 10);

	if (Number.isNaN(numberifiedA)) {
		if (Number.isNaN(numberifiedB)) {
			return aNumber.localeCompare(bNumber);
		}
		return 1;
	}

	if (Number.isNaN(numberifiedB)) {
		return -1;
	}
	return numberifiedA - numberifiedB;
};

const JOURNEY_ITEM_PREFIX = "journey-";
const JOINED_JOURNEYS_MINUTES = 2;

const escapeHtml = (value: string) =>
	value.replaceAll("&", "&amp;").replaceAll("<", "&lt;").replaceAll(">", "&gt;").replaceAll('"', "&quot;");

const toTimelineDate = (value: Dayjs, timezone?: string) => {
	return new Date(dayjsTz(value, timezone).format("YYYY-MM-DDTHH:mm:ss.SSS"));
};

export function LineVehiclesTimeline({ lineId, date }: Readonly<LineVehiclesTimelineProps>) {
	const containerRef = useRef<HTMLDivElement>(null);
	const timelineRef = useRef<Timeline | null>(null);
	const [groups] = useState(() => new DataSet());
	const [items] = useState(() => new DataSet());
	const navigate = useNavigate();

	const { data: line } = useSuspenseQuery(GetLineQuery(lineId));
	const { data: network } = useSuspenseQuery(GetNetworkQuery(line.networkId, true));
	const { data: rawAssignments } = useSuspenseQuery(GetLineVehicleAssignmentsQuery(lineId, date));
	const journeyActivitiesEnabled = useJourneyActivitiesFeature();
	const assignments = useMemo(
		() =>
			journeyActivitiesEnabled
				? rawAssignments
				: { ...rawAssignments, vehicles: rawAssignments.vehicles.map((vehicle) => ({ ...vehicle, journeys: [] })) },
		[rawAssignments, journeyActivitiesEnabled],
	);

	const timezone = resolveTimezone(network.timezone);
	const canOpenCalls = journeyActivitiesEnabled && network.activityLevel === "JOURNEY_CALLS";
	const [openedJourneyId, setOpenedJourneyId] = useState<number>();
	const currentDate = dayjs.tz(date, timezone);

	const { newGroups, newItems, minStartedAt, maxUpdatedAt } = useMemo(() => {
		const now = dayjs().tz(timezone);
		const groups = assignments.vehicles
			.toSorted((a, b) => numberSort(a.number, b.number))
			.map((a) => ({
				id: a.id,
				number: a.number,
				content: `<div class="flex items-center gap-1">n°${a.number}${a.designation ? ` <span class="hidden text-muted-foreground text-sm lg:block">${a.designation}</span>` : ""}</div>`,
			}));

		const items = assignments.vehicles.flatMap((a) => {
			if (a.journeys.length > 0) {
				return a.journeys.map((journey, index) => {
					const start = dayjs(journey.startedAt).tz(timezone);
					const end = journey.ongoing ? now : dayjs(journey.updatedAt).tz(timezone);
					const previous = a.journeys[index - 1];
					const next = a.journeys[index + 1];
					const joinedStart =
						previous !== undefined && start.diff(dayjs(previous.updatedAt), "minutes", true) <= JOINED_JOURNEYS_MINUTES;
					const joinedEnd =
						next !== undefined && dayjs(next.startedAt).diff(end, "minutes", true) <= JOINED_JOURNEYS_MINUTES;
					const drawnEnd = joinedEnd && next !== undefined ? dayjs(next.startedAt).tz(timezone) : end;
					const timeRange = journey.ongoing
						? `${m.line_assignments_since()} <span class="font-bold">${start.format("HH:mm")}</span>`
						: `<span class="font-bold">${start.format("HH:mm")}</span> - <span class="font-bold">${end.format("HH:mm")}</span>`;
					const content = journey.ongoing
						? `<span class="hidden @[7rem]:inline">${m.line_assignments_since()}&nbsp;</span><span class="font-bold">${start.format("HH:mm")}</span>`
						: `<span class="font-bold">${start.format("HH:mm")}</span><span class="hidden @[6rem]:inline">&nbsp;-&nbsp;<span class="font-bold">${end.format("HH:mm")}</span></span>`;
					const details = [
						escapeHtml(journey.tripId),
						journey.voitureNumber !== null
							? escapeHtml(m.journey_activity_voiture({ number: journey.voitureNumber }))
							: undefined,
						escapeHtml(
							`${journey.origin.name ?? m.journey_activity_unknown_stop()} → ${journey.terminus.name ?? m.journey_activity_unknown_stop()}`,
						),
					].filter(Boolean);

					return {
						id: `${JOURNEY_ITEM_PREFIX}${journey.id}`,
						group: a.id,
						start: toTimelineDate(start, timezone),
						end: toTimelineDate(drawnEnd.isAfter(start) ? drawnEnd : end, timezone),
						type: "range",
						align: "left",
						className: [
							"journey-item",
							joinedStart && "joined-start",
							joinedEnd && "joined-end",
							canOpenCalls && journey.hasCalls && "cursor-pointer",
						]
							.filter(Boolean)
							.join(" "),
						content: `<div class="@container w-full"><div class="leading-none overflow-hidden whitespace-nowrap text-center">${content}</div></div>`,
						title: `<div>${timeRange}</div>${details.map((detail) => `<div>${detail}</div>`).join("")}`,
					};
				});
			}

			return a.activities.map((act, index) => {
				const start = dayjs(act.startedAt).tz(timezone);
				const end = act.endedAt ? dayjs(act.endedAt).tz(timezone) : undefined;
				const timeRange = end
					? `<span class="font-bold">${start.format("HH:mm")}</span> - <span class="font-bold">${end.format("HH:mm")}</span>`
					: `${m.line_assignments_since()} <span class="font-bold">${start.format("HH:mm")}</span>`;

				return {
					id: `${a.id}-${index}-${act.startedAt}`,
					group: a.id,
					start: toTimelineDate(start, timezone),
					end: toTimelineDate(end ?? now, timezone),
					type: "range",
					content: `<div class="leading-none overflow-hidden whitespace-nowrap">${timeRange}</div>`,
					title: `<div>${timeRange}</div>`,
				};
			});
		});

		let min = dayjs.tz("2099-12-31", timezone);
		let max = dayjs.tz("2000-01-01", timezone);

		for (const vehicle of assignments.vehicles) {
			for (const activity of vehicle.activities) {
				const startedAt = dayjs(activity.startedAt).tz(timezone);
				const endedAt = activity.endedAt ? dayjs(activity.endedAt).tz(timezone) : now;
				if (startedAt.isBefore(min)) min = startedAt;
				if (endedAt.isAfter(max)) max = endedAt;
			}
		}

		// Aucune activité : les bornes restent inversées, on retombe sur la journée sélectionnée.
		if (max.isBefore(min)) {
			const selectedDay = dayjs.tz(date, timezone);
			min = selectedDay.startOf("day");
			max = selectedDay.endOf("day");
		}

		return { newGroups: groups, newItems: items, minStartedAt: min, maxUpdatedAt: max };
	}, [assignments, timezone, date, canOpenCalls]);

	const accessibleRows = useMemo(
		() =>
			assignments.vehicles
				.toSorted((a, b) => numberSort(a.number, b.number))
				.map((vehicle) => ({
					...vehicle,
					activities: vehicle.activities.map((activity) => ({
						start: dayjs(activity.startedAt).tz(timezone),
						end: activity.endedAt ? dayjs(activity.endedAt).tz(timezone) : undefined,
					})),
					journeys: vehicle.journeys.map((journey) => {
						const start = dayjs(journey.startedAt).tz(timezone);
						const range = journey.ongoing
							? `${m.line_assignments_since()} ${start.format("HH:mm")}`
							: m.line_assignments_range({
									start: start.format("HH:mm"),
									end: dayjs(journey.updatedAt).tz(timezone).format("HH:mm"),
								});
						return {
							...journey,
							label: [
								range,
								journey.tripId,
								journey.voitureNumber !== null
									? m.journey_activity_voiture({ number: journey.voitureNumber })
									: undefined,
							]
								.filter(Boolean)
								.join(", "),
						};
					}),
				})),
		[assignments, timezone],
	);

	// Applique les données courantes aux DataSets. Extrait en effect event pour pouvoir être
	// appelé au moment de la construction de la timeline, sans dépendre d'un rendu supplémentaire.
	const syncDataSets = useEffectEvent(() => {
		groups.update(newGroups);
		items.update(newItems);

		const currentGroupIds = new Set(newGroups.map((g) => g.id));
		const groupsToRemove = groups.getIds().filter((id) => !currentGroupIds.has(id as number));
		if (groupsToRemove.length > 0) groups.remove(groupsToRemove);

		const currentItemIds = new Set(newItems.map((i) => i.id));
		const itemsToRemove = items.getIds().filter((id) => !currentItemIds.has(id as string));
		if (itemsToRemove.length > 0) items.remove(itemsToRemove);
	});

	const getBounds = useEffectEvent(() => ({
		min: toTimelineDate(minStartedAt.subtract(1, "hour"), timezone),
		max: toTimelineDate(maxUpdatedAt.add(1, "hour"), timezone),
	}));

	const getWindow = useEffectEvent(() => ({
		start: toTimelineDate(currentDate.startOf("day").add(4, "hours"), timezone),
		end: toTimelineDate(currentDate.endOf("day").add(2, "hours"), timezone),
	}));

	const handleClick = useEffectEvent(
		(props: { what?: string | null; group?: string | number | null; item?: string | number | null }) => {
			if (props.what === "group-label" && props.group) {
				void navigate({ to: "/data/vehicles/$vehicleId", params: { vehicleId: String(props.group) } });
				return;
			}

			if (
				canOpenCalls &&
				props.what === "item" &&
				typeof props.item === "string" &&
				props.item.startsWith(JOURNEY_ITEM_PREFIX)
			) {
				const journeyId = Number(props.item.slice(JOURNEY_ITEM_PREFIX.length));
				const journey = assignments.vehicles.flatMap((vehicle) => vehicle.journeys).find(({ id }) => id === journeyId);
				if (journey?.hasCalls) setOpenedJourneyId(journeyId);
			}
		},
	);

	useEffect(() => {
		const container = containerRef.current;
		if (container === null) return;

		const options = {
			showCurrentTime: true,
			stack: false,
			locale: getLocale(),
			orientation: "top",
			align: "center",
			maxHeight: `calc(100svh - ${window.innerWidth >= 640 ? 316 : 260}px)`,
			zoomKey: "altKey",
			verticalScroll: true,
			horizontalScroll: true,
			xss: { disabled: false, filterOptions: { whiteList: { div: ["class"], span: ["class"] } } },
			groupOrder: (a: { number: string }, b: { number: string }) => numberSort(a.number, b.number),
			...getBounds(),
		} satisfies TimelineOptions;

		// Les DataSets sont remplis AVANT la construction : la timeline naît avec ses données.
		// Sans ça, elle serait créée vide et n'aurait été alimentée qu'au rendu suivant — rendu
		// qui n'a pas toujours lieu (suspension d'une query, <Activity>, remount).
		syncDataSets();

		const currentTimeline = new Timeline(
			container,
			items as unknown as DataItemCollectionType,
			groups as unknown as DataGroupCollectionType,
			options,
		);
		currentTimeline.on("click", handleClick);
		timelineRef.current = currentTimeline;

		// vis-timeline naît en `visibility: hidden` et ne se dévoile qu'à la fin de son premier
		// dessin. Or ce dessin n'est réputé terminé que si aucune fenêtre n'a été passée en
		// options : sinon la bibliothèque attend un « rangechanged » qui ne vient jamais, la
		// fenêtre initiale étant déjà celle demandée. La timeline restait donc invisible jusqu'au
		// premier redimensionnement. La fenêtre est donc posée après la construction, et non en
		// options — synchroniquement, pour que le premier dessin ait déjà le bon cadrage.
		const { start, end } = getWindow();
		currentTimeline.setWindow(start, end, { animation: false });

		// Contrepartie : sans fenêtre en options, vis-timeline effectue un `fit()` automatique
		// sur l'amplitude des données lors de son premier dessin. On rétablit notre cadrage juste
		// derrière (nos listeners passent après ceux de la bibliothèque) avant la frame suivante.
		let initialFitOverridden = false;
		const overrideInitialFit = () => {
			if (initialFitOverridden) return;
			initialFitOverridden = true;
			currentTimeline.setWindow(start, end, { animation: false });
		};
		currentTimeline.on("changed", overrideInitialFit);

		// Le conteneur peut encore mesurer 0px à la construction (révélé juste après par
		// <Activity> ou par la levée d'un Suspense) : vis-timeline dessinerait alors dans le vide.
		const resizeObserver = new ResizeObserver(() => currentTimeline.redraw());
		resizeObserver.observe(container);

		return () => {
			resizeObserver.disconnect();
			currentTimeline.off("changed", overrideInitialFit);
			timelineRef.current = null;
			currentTimeline.destroy();
		};
	}, [items, groups]);

	useEffect(() => {
		const update = () => {
			timelineRef.current?.setCurrentTime(toTimelineDate(dayjs(), timezone));
		};

		update();
		const interval = setInterval(update, 10_000);

		return () => clearInterval(interval);
	}, [timezone]);

	// biome-ignore lint/correctness/useExhaustiveDependencies: doit se relancer à chaque changement de données, lues via des effect events
	useEffect(() => {
		const timeline = timelineRef.current;
		if (timeline === null) return;

		syncDataSets();
		timeline.setOptions(getBounds());
	}, [newGroups, newItems, minStartedAt, maxUpdatedAt, timezone]);

	// Recadre la fenêtre visible uniquement sur changement de jour, pour ne pas écraser
	// le zoom/défilement de l'utilisateur à chaque rafraîchissement des données.
	// biome-ignore lint/correctness/useExhaustiveDependencies: la fenêtre est lue via un effect event
	useEffect(() => {
		const timeline = timelineRef.current;
		if (timeline === null) return;

		const { start, end } = getWindow();
		timeline.setWindow(start, end, { animation: false });
	}, [date, timezone]);

	return (
		<>
			<style>
				{`
			.vis-timeline-custom .vis-timeline {
				border: none;
				font-family: inherit;
			}

			.vis-timeline-custom .vis-item {
				background-color: #${line.color};
				border-color: #${line.textColor};
				color: #${line.textColor};
			}

			.vis-timeline-custom .vis-label {
				color: var(--foreground);
				cursor: pointer;
			}
			
			.vis-time-axis .vis-grid.vis-minor {
				border-color: var(--border);
			}

			.vis-timeline-custom .vis-time-axis .vis-text {
				color: var(--muted-foreground);
			}

			.vis-timeline-custom .vis-panel.vis-background.vis-vertical {
				border-left: 1px solid var(--border);
			}

			.vis-timeline-custom .vis-panel.vis-bottom, 
			.vis-timeline-custom .vis-panel.vis-center, 
			.vis-timeline-custom .vis-panel.vis-left, 
			.vis-timeline-custom .vis-panel.vis-right, 
			.vis-timeline-custom .vis-panel.vis-top {
				border-color: var(--border);
			}

			.vis-timeline-custom .vis-item.journey-item .vis-item-content {
				box-sizing: border-box;
				width: 100%;
				padding: 5px 4px;
			}

			.vis-timeline-custom .vis-item.journey-item.joined-start {
				border-left-width: 0;
				border-top-left-radius: 0;
				border-bottom-left-radius: 0;
			}

			.vis-timeline-custom .vis-item.journey-item.joined-end {
				border-top-right-radius: 0;
				border-bottom-right-radius: 0;
			}

			.vis-item.vis-range {
				border-radius: var(--radius);
			}
			
			.vis-label.vis-group-level-0 {
				display: flex;
				align-items: center;
			}
				`}
			</style>
			<Activity mode={assignments.vehicles.length > 0 ? "visible" : "hidden"}>
				<div className="peer sr-only focus-within:not-sr-only focus-within:block focus-within:rounded-lg focus-within:border focus-within:text-sm">
					<table className="w-full">
						<caption className="p-2 text-start font-bold">
							{m.line_assignments_table_caption({ date: currentDate.format("dddd D MMMM YYYY") })}
						</caption>
						<thead>
							<tr>
								<th className="p-2 text-start" scope="col">
									{m.line_assignments_column_vehicle()}
								</th>
								<th className="p-2 text-start" scope="col">
									{m.line_assignments_column_designation()}
								</th>
								<th className="p-2 text-start" scope="col">
									{m.line_assignments_column_activities()}
								</th>
							</tr>
						</thead>
						<tbody>
							{accessibleRows.map((vehicle) => (
								<tr className="border-t" key={vehicle.id}>
									<th className="p-2 text-start" scope="row">
										<Link params={{ vehicleId: String(vehicle.id) }} to="/data/vehicles/$vehicleId">
											n°{vehicle.number}
										</Link>
									</th>
									<td className="p-2">{vehicle.designation}</td>
									<td className="p-2">
										{vehicle.journeys.length > 0 ? (
											<ul>
												{vehicle.journeys.map((journey) => (
													<li key={journey.id}>
														{canOpenCalls && journey.hasCalls ? (
															<button
																aria-haspopup="dialog"
																className="text-start underline"
																onClick={() => setOpenedJourneyId(journey.id)}
																type="button"
															>
																{journey.label}
															</button>
														) : (
															journey.label
														)}
													</li>
												))}
											</ul>
										) : (
											<ul>
												{vehicle.activities.map(({ start, end }) => (
													<li key={start.valueOf()}>
														{end
															? m.line_assignments_range({ start: start.format("HH:mm"), end: end.format("HH:mm") })
															: `${m.line_assignments_since()} ${start.format("HH:mm")}`}
													</li>
												))}
											</ul>
										)}
									</td>
								</tr>
							))}
						</tbody>
					</table>
				</div>
				<div
					aria-hidden="true"
					className="border rounded-lg bg-white dark:bg-neutral-900 vis-timeline-custom peer-focus-within:hidden"
					ref={containerRef}
				/>
			</Activity>
			{assignments.vehicles.length === 0 ? (
				<p className="mt-4 text-center text-muted-foreground">{m.line_assignments_empty()}</p>
			) : null}
			{canOpenCalls && (
				<JourneyCallsDialog journeyActivityId={openedJourneyId} onClose={() => setOpenedJourneyId(undefined)} />
			)}
		</>
	);
}
