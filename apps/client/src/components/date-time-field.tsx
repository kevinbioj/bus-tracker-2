import dayjs from "dayjs";
import { CalendarClockIcon, XIcon } from "lucide-react";
import { useState } from "react";

import { Button } from "~/components/ui/button";
import { Calendar } from "~/components/ui/calendar";
import { Input } from "~/components/ui/input";
import { Popover, PopoverContent, PopoverTrigger } from "~/components/ui/popover";
import { cn } from "~/utils/cn";

type DateTimeFieldProps = {
	id?: string;
	value: string | null;
	onChange: (value: string | null) => void;
	placeholder: string;
	clearLabel: string;
	nowLabel: string;
	"aria-invalid"?: boolean;
	"aria-describedby"?: string;
};

export function DateTimeField({
	id,
	value,
	onChange,
	placeholder,
	clearLabel,
	nowLabel,
	"aria-invalid": ariaInvalid,
	"aria-describedby": ariaDescribedBy,
}: Readonly<DateTimeFieldProps>) {
	const [open, setOpen] = useState(false);
	const current = value === null ? null : dayjs(value);

	const emit = (next: dayjs.Dayjs) => onChange(next.second(0).millisecond(0).toISOString());

	const onDateSelect = (date: Date | undefined) => {
		if (date === undefined) return;
		const time = current ?? dayjs().hour(12).minute(0);
		emit(dayjs(date).hour(time.hour()).minute(time.minute()));
	};

	const onTimeChange = (time: string) => {
		const [hours, minutes] = time.split(":").map(Number);
		if (hours === undefined || minutes === undefined || Number.isNaN(hours) || Number.isNaN(minutes)) return;
		emit((current ?? dayjs()).hour(hours).minute(minutes));
	};

	return (
		<div className="relative">
			<Popover onOpenChange={setOpen} open={open}>
				<PopoverTrigger
					render={
						<Button
							aria-describedby={ariaDescribedBy}
							aria-invalid={ariaInvalid}
							className={cn("w-full justify-start pl-3 font-normal", current !== null && "pr-9")}
							id={id}
							type="button"
							variant="outline"
						>
							<CalendarClockIcon className="size-4 text-muted-foreground" />
							{current === null ? (
								<span className="truncate text-muted-foreground">{placeholder}</span>
							) : (
								<span className="truncate">{current.format("L LT")}</span>
							)}
						</Button>
					}
				/>
				<PopoverContent align="start" className="w-auto gap-0 overflow-hidden p-0" positionerClassName="z-10000">
					<Calendar
						captionLayout="dropdown"
						defaultMonth={current?.toDate()}
						mode="single"
						onSelect={onDateSelect}
						selected={current?.toDate()}
					/>
					<div className="flex items-center gap-2 border-t p-2">
						<Input
							className="flex-1"
							onChange={(event) => onTimeChange(event.target.value)}
							type="time"
							value={current?.format("HH:mm") ?? ""}
						/>
						<Button onClick={() => emit(dayjs())} size="sm" type="button" variant="outline">
							{nowLabel}
						</Button>
					</div>
				</PopoverContent>
			</Popover>
			{current !== null && (
				<Button
					aria-label={clearLabel}
					className="absolute top-1/2 right-1 -translate-y-1/2"
					onClick={() => onChange(null)}
					size="icon-xs"
					title={clearLabel}
					type="button"
					variant="ghost"
				>
					<XIcon className="size-3.5" />
				</Button>
			)}
		</div>
	);
}
