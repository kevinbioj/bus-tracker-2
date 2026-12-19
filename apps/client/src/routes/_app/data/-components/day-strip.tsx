import dayjs from "dayjs";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { type ComponentType, type ReactNode, type Ref, useEffect, useMemo, useRef } from "react";

import { buttonVariants } from "~/components/ui/button";
import * as m from "~/paraglide/messages";
import { PeriodNavigator } from "~/routes/_app/data/-components/period-navigator";
import { cn } from "~/utils/cn";

export type DayLinkProps = {
	date: string;
	className?: string;
	children: ReactNode;
	ref?: Ref<HTMLAnchorElement>;
};

type DayStripProps = {
	activeMonths: string[];
	activeDays: string[];
	selectedDate: string;
	DayLink: ComponentType<DayLinkProps>;
	sticky?: boolean;
};

const monthNavigationClassName = "transition-opacity hover:opacity-70 active:not-aria-[haspopup]:translate-y-px";

export function DayStrip({ activeMonths, activeDays, selectedDate, DayLink, sticky }: Readonly<DayStripProps>) {
	const currentDate = dayjs(selectedDate);
	const month = activeMonths.includes(currentDate.format("YYYY-MM"))
		? currentDate.format("YYYY-MM")
		: (activeMonths[activeMonths.length - 1] ?? dayjs().format("YYYY-MM"));
	const currentMonthIndex = activeMonths.indexOf(month);
	const previousMonth = currentMonthIndex > 0 ? activeMonths[currentMonthIndex - 1] : undefined;
	const nextMonth = currentMonthIndex < activeMonths.length - 1 ? activeMonths[currentMonthIndex + 1] : undefined;

	const currentDateRef = useRef<HTMLAnchorElement>(null);

	const daysInMonth = useMemo(() => {
		const startOfMonth = dayjs(month).startOf("month");
		const days = [];
		for (let i = 0; i < startOfMonth.daysInMonth(); i++) {
			days.push(startOfMonth.add(i, "day"));
		}
		return days;
	}, [month]);

	// biome-ignore lint/correctness/useExhaustiveDependencies: should react on month change
	useEffect(() => {
		currentDateRef.current?.scrollIntoView({
			behavior: "auto",
			inline: "center",
			block: "nearest",
		});
	}, [currentDate.format("YYYY-MM")]);

	const content = (
		<>
			<PeriodNavigator
				className="mb-2"
				previous={
					previousMonth !== undefined ? (
						<DayLink
							className={monthNavigationClassName}
							date={dayjs(previousMonth).endOf("month").format("YYYY-MM-DD")}
						>
							<ChevronLeft
								aria-label={m.period_previous()}
								className="mx-auto"
								color="white"
								width={32}
								height={32}
								strokeWidth={2.5}
							/>
						</DayLink>
					) : (
						<div />
					)
				}
				next={
					nextMonth !== undefined ? (
						<DayLink className={monthNavigationClassName} date={dayjs(nextMonth).startOf("month").format("YYYY-MM-DD")}>
							<ChevronRight
								aria-label={m.period_next()}
								className="mx-auto"
								color="white"
								width={32}
								height={32}
								strokeWidth={2.5}
							/>
						</DayLink>
					) : (
						<div />
					)
				}
			>
				<span className="hidden lg:inline">{m.activity_of()}</span>
				{dayjs(month).format("MMMM YYYY")}
			</PeriodNavigator>

			<div className="flex gap-1 overflow-x-auto pb-2 no-scrollbar">
				{daysInMonth.map((d) => {
					const dateStr = d.format("YYYY-MM-DD");
					const isSelected = currentDate.format("YYYY-MM-DD") === dateStr;
					const isFuture = d.isAfter(dayjs(), "day");
					const hasData = activeDays.includes(dateStr);

					const dayClassName = "relative flex flex-col gap-0 items-center justify-center h-full min-w-12 py-1";
					const dayContent = (
						<>
							<span aria-hidden="true" className="uppercase">
								{d.format("ddd")}
							</span>
							<span aria-hidden="true" className="font-bold text-lg">
								{d.format("DD")}
							</span>
							<span className="sr-only">{d.format("dddd D MMMM")}</span>
						</>
					);

					if (isFuture || !hasData) {
						return (
							<div
								className={cn(buttonVariants({ variant: "secondary", size: "sm" }), dayClassName, "opacity-50")}
								key={dateStr}
							>
								{dayContent}
							</div>
						);
					}

					return (
						<DayLink
							className={cn(
								buttonVariants({ variant: isSelected ? "branding-default" : "secondary", size: "sm" }),
								dayClassName,
							)}
							date={dateStr}
							key={dateStr}
							ref={isSelected ? currentDateRef : undefined}
						>
							{dayContent}
						</DayLink>
					);
				})}
			</div>
		</>
	);

	if (!sticky) return content;

	return <div className="sticky top-(--header-height) z-10 bg-background pt-1">{content}</div>;
}
