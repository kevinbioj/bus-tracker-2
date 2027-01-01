import type { StopEquipment } from "@bus-tracker/contracts";
import { ArrowUpDownIcon } from "lucide-react";
import { useState } from "react";

import { StopEquipmentsDialog } from "~/components/stop-equipments/stop-equipments-dialog";
import { InformationChip } from "~/components/vehicles-map/vehicles-markers/popup/information-chip";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";

type StopEquipmentsButtonProps = {
	equipments: StopEquipment[];
	className?: string;
};

export function StopEquipmentsButton({ equipments, className }: Readonly<StopEquipmentsButtonProps>) {
	const [open, setOpen] = useState(false);
	if (equipments.length === 0) return null;

	const outOfServiceCount = equipments.filter(({ status }) => status === "OUT_OF_SERVICE").length;
	const label =
		outOfServiceCount > 0 ? m.stop_equipments_out_of_service({ count: outOfServiceCount }) : m.stop_equipments_title();

	return (
		<span className="flex shrink-0">
			<InformationChip
				aria-label={label}
				className={cn(
					"shrink-0 justify-center",
					outOfServiceCount > 0
						? "bg-orange-600 text-white dark:bg-orange-500"
						: "w-6 bg-neutral-200 px-0 text-neutral-800 dark:bg-neutral-700 dark:text-neutral-100",
					className,
				)}
				icon={<ArrowUpDownIcon className="size-full" />}
				label={outOfServiceCount > 0 ? String(outOfServiceCount) : undefined}
				size="md"
				title={label}
				onClick={() => setOpen(true)}
			/>
			<StopEquipmentsDialog equipments={equipments} open={open} onOpenChange={setOpen} />
		</span>
	);
}
