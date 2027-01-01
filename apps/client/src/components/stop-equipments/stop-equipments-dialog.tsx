import type { StopEquipment } from "@bus-tracker/contracts";
import dayjs from "dayjs";
import { ClockIcon, InfoIcon, type LucideIcon, WrenchIcon } from "lucide-react";

import { Accordion, AccordionContent, AccordionItem, AccordionTrigger } from "~/components/ui/accordion";
import { Button } from "~/components/ui/button";
import {
	Dialog,
	DialogClose,
	DialogContent,
	DialogDescription,
	DialogFooter,
	DialogHeader,
	DialogTitle,
} from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";

const typeTitles: [StopEquipment["type"], () => string][] = [
	["ELEVATOR", m.stop_equipments_elevators],
	["ESCALATOR", m.stop_equipments_escalators],
	["MOVING_WALKWAY", m.stop_equipments_moving_walkways],
];

const statusDetails: Record<StopEquipment["status"], { label: () => string; classes: string }> = {
	IN_SERVICE: { label: m.stop_equipment_in_service, classes: "bg-green-700 text-white dark:bg-green-600" },
	OUT_OF_SERVICE: { label: m.stop_equipment_out_of_service, classes: "bg-orange-700 text-white dark:bg-orange-600" },
	UNKNOWN: {
		label: m.stop_equipment_unknown,
		classes: "bg-neutral-200 text-neutral-800 dark:bg-neutral-700 dark:text-neutral-100",
	},
};

const causeLabels: Record<NonNullable<StopEquipment["cause"]>, () => string> = {
	FAILURE: m.stop_equipment_cause_failure,
	WORKS: m.stop_equipment_cause_works,
	MAINTENANCE: m.stop_equipment_cause_maintenance,
	VANDALISM: m.stop_equipment_cause_vandalism,
};

function formatExpectedReturn(expectedReturnAt?: string) {
	if (expectedReturnAt === undefined) return;
	const expectedReturn = dayjs(expectedReturnAt);
	const now = dayjs();
	if (!expectedReturn.isAfter(now)) return;
	return expectedReturn.isSame(now, "day")
		? m.stop_equipment_return_today({ time: expectedReturn.format("LT") })
		: m.stop_equipment_return_on({ date: expectedReturn.format("L") });
}

function getDetails({ status, cause, expectedReturnAt, description }: StopEquipment) {
	const outOfService = status === "OUT_OF_SERVICE";
	const details: [LucideIcon, string | undefined][] = [
		[WrenchIcon, outOfService && cause !== undefined ? causeLabels[cause]() : undefined],
		[ClockIcon, outOfService ? formatExpectedReturn(expectedReturnAt) : undefined],
		[InfoIcon, description],
	];
	return details.flatMap(([Icon, text]) => (text !== undefined ? [{ Icon, text }] : []));
}

function EquipmentHeading({ equipment, className }: Readonly<{ equipment: StopEquipment; className?: string }>) {
	const status = statusDetails[equipment.status];
	return (
		<span className="min-w-0 flex-1 space-y-1">
			<span
				className={cn("inline-block rounded-sm px-1 py-0.5 text-[11px] font-semibold leading-none", status.classes)}
			>
				{status.label()}
			</span>
			<span className={cn("block font-bold leading-snug text-foreground", className)}>
				{equipment.name ?? m.stop_equipment_unknown_location()}
			</span>
		</span>
	);
}

function EquipmentItem({ equipment }: Readonly<{ equipment: StopEquipment }>) {
	const details = getDetails(equipment);
	if (details.length === 0) {
		return (
			<div className="flex py-2.5 not-last:border-b">
				<EquipmentHeading equipment={equipment} />
			</div>
		);
	}

	return (
		<AccordionItem value={equipment.id}>
			<AccordionTrigger className="gap-2 hover:no-underline">
				<EquipmentHeading
					className="line-clamp-2 group-aria-expanded/accordion-trigger:line-clamp-none"
					equipment={equipment}
				/>
			</AccordionTrigger>
			<AccordionContent className="space-y-1.5">
				{details.map(({ Icon, text }) => (
					<div className="flex gap-2 text-foreground" key={text}>
						<Icon aria-hidden className="mt-0.5 size-4 shrink-0 text-muted-foreground" />
						<span className="min-w-0">{text}</span>
					</div>
				))}
			</AccordionContent>
		</AccordionItem>
	);
}

type StopEquipmentsDialogProps = {
	equipments: StopEquipment[];
	open: boolean;
	onOpenChange: (open: boolean) => void;
};

export function StopEquipmentsDialog({ equipments, open, onOpenChange }: Readonly<StopEquipmentsDialogProps>) {
	return (
		<Dialog open={open} onOpenChange={onOpenChange}>
			<DialogContent
				aria-describedby="stop-equipments-dialog-description"
				forceOverlay
				className="max-h-[85dvh] grid-rows-[auto_minmax(0,1fr)_auto]"
			>
				<DialogHeader>
					<DialogTitle>{m.stop_equipments_title()}</DialogTitle>
				</DialogHeader>
				<DialogDescription
					className="min-h-0 space-y-4 overflow-y-auto overscroll-contain px-0.5 pb-1"
					id="stop-equipments-dialog-description"
					render={<div />}
				>
					{typeTitles.map(([type, title]) => {
						const items = equipments
							.filter((equipment) => equipment.type === type)
							.toSorted((a, b) => Number(b.status === "OUT_OF_SERVICE") - Number(a.status === "OUT_OF_SERVICE"));
						if (items.length === 0) return null;
						return (
							<section key={type}>
								<h3 className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">{title()}</h3>
								<Accordion defaultValue={equipments.length === 1 ? [items[0]!.id] : []} multiple>
									{items.map((equipment) => (
										<EquipmentItem equipment={equipment} key={equipment.id} />
									))}
								</Accordion>
							</section>
						);
					})}
				</DialogDescription>
				<DialogFooter>
					<DialogClose render={<Button type="button">{m.service_alerts_close()}</Button>} />
				</DialogFooter>
			</DialogContent>
		</Dialog>
	);
}
