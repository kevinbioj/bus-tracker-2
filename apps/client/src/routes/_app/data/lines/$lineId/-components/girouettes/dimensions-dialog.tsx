import { useEffect, useEffectEvent, useState } from "react";

import { Button } from "~/components/ui/button";
import {
	Dialog,
	DialogContent,
	DialogDescription,
	DialogFooter,
	DialogHeader,
	DialogTitle,
} from "~/components/ui/dialog";
import { Input } from "~/components/ui/input";
import { Label } from "~/components/ui/label";
import * as m from "~/paraglide/messages";

export type GirouetteDimensions = { height: number; rnWidth: number; destinationWidth: number };

const SECRET_SEQUENCE = "dimensions";
const MAX_HEIGHT = 128;
const MAX_WIDTH = 1024;
const MAX_DISPLAY_WIDTH = 2048;

function isTypingTarget(target: EventTarget | null) {
	if (!(target instanceof HTMLElement)) return false;
	if (target.isContentEditable) return true;
	if (target.closest('[role="dialog"], [role="alertdialog"]') !== null) return true;
	return ["INPUT", "TEXTAREA", "SELECT"].includes(target.tagName);
}

function useSecretSequence(sequence: string, onMatch: () => void) {
	const handleMatch = useEffectEvent(onMatch);

	useEffect(() => {
		let buffer = "";
		const onKeyDown = (event: KeyboardEvent) => {
			if (event.ctrlKey || event.metaKey || event.altKey || event.key.length !== 1) return;
			if (isTypingTarget(event.target)) {
				buffer = "";
				return;
			}
			buffer = (buffer + event.key.toLowerCase()).slice(-sequence.length);
			if (buffer === sequence) {
				buffer = "";
				handleMatch();
			}
		};
		document.addEventListener("keydown", onKeyDown);
		return () => document.removeEventListener("keydown", onKeyDown);
	}, [sequence]);
}

function parseDimension(value: string, min: number, max: number) {
	if (!/^\d+$/.test(value.trim())) return null;
	const parsed = Number(value);
	return parsed >= min && parsed <= max ? parsed : null;
}

export type GirouetteSize = { dimensions: GirouetteDimensions | null; width: number | null };

type DimensionsDialogProps = {
	current: GirouetteDimensions;
	isCustom: boolean;
	width: number | null;
	onChange: (size: GirouetteSize) => void;
};

export function DimensionsDialog({ current, isCustom, width, onChange }: Readonly<DimensionsDialogProps>) {
	const [open, setOpen] = useState(false);
	const [height, setHeight] = useState("");
	const [rnWidth, setRnWidth] = useState("");
	const [destinationWidth, setDestinationWidth] = useState("");
	const [displayWidth, setDisplayWidth] = useState("");

	useSecretSequence(SECRET_SEQUENCE, () => {
		setHeight(String(current.height));
		setRnWidth(String(current.rnWidth));
		setDestinationWidth(String(current.destinationWidth));
		setDisplayWidth(width === null ? "" : String(width));
		setOpen(true);
	});

	const parsed = {
		height: parseDimension(height, 1, MAX_HEIGHT),
		rnWidth: parseDimension(rnWidth, 0, MAX_WIDTH),
		destinationWidth: parseDimension(destinationWidth, 1, MAX_WIDTH),
	};
	const isMatrixValid = parsed.height !== null && parsed.rnWidth !== null && parsed.destinationWidth !== null;
	const parsedDisplayWidth = displayWidth.trim() === "" ? null : parseDimension(displayWidth, 1, MAX_DISPLAY_WIDTH);
	const isDisplayWidthValid = displayWidth.trim() === "" || parsedDisplayWidth !== null;

	const apply = () => {
		if (!isMatrixValid || !isDisplayWidthValid) return;
		onChange({ dimensions: parsed as GirouetteDimensions, width: parsedDisplayWidth });
		setOpen(false);
	};

	const resetMatrix = () => {
		if (!isDisplayWidthValid) return;
		onChange({ dimensions: null, width: parsedDisplayWidth });
		setOpen(false);
	};

	const matrixFields = [
		{
			id: "girouette-height",
			label: m.line_girouettes_form_dimensions_height(),
			value: height,
			set: setHeight,
			min: 1,
			max: MAX_HEIGHT,
		},
		{
			id: "girouette-rn-width",
			label: m.line_girouettes_form_dimensions_rn_width(),
			value: rnWidth,
			set: setRnWidth,
			min: 0,
			max: MAX_WIDTH,
		},
		{
			id: "girouette-destination-width",
			label: m.line_girouettes_form_dimensions_destination_width(),
			value: destinationWidth,
			set: setDestinationWidth,
			min: 1,
			max: MAX_WIDTH,
		},
	];

	return (
		<Dialog open={open} onOpenChange={setOpen}>
			<DialogContent>
				<form
					className="grid gap-4"
					onSubmit={(event) => {
						event.preventDefault();
						event.stopPropagation();
						apply();
					}}
				>
					<DialogHeader>
						<DialogTitle>{m.line_girouettes_form_dimensions_title()}</DialogTitle>
						<DialogDescription>
							{isCustom ? m.line_girouettes_form_dimensions_custom() : m.line_girouettes_form_dimensions_auto()}
						</DialogDescription>
					</DialogHeader>

					<div className="grid gap-x-3 gap-y-3 sm:grid-cols-3 sm:grid-rows-[auto_auto]">
						{matrixFields.map((field) => (
							<div className="grid gap-2 sm:row-span-2 sm:grid-rows-subgrid" key={field.id}>
								<Label className="self-end" htmlFor={field.id}>
									{field.label}
								</Label>
								<Input
									id={field.id}
									type="number"
									inputMode="numeric"
									min={field.min}
									max={field.max}
									step={1}
									value={field.value}
									aria-invalid={parseDimension(field.value, field.min, field.max) === null}
									onChange={(event) => field.set(event.target.value)}
								/>
							</div>
						))}
					</div>

					<p className="-mt-2 text-xs text-muted-foreground tabular-nums">
						{isMatrixValid
							? m.line_girouettes_form_bitmap_size({
									width: String(parsed.rnWidth! + parsed.destinationWidth!),
									height: String(parsed.height),
								})
							: m.line_girouettes_form_dimensions_invalid({ maxHeight: MAX_HEIGHT, maxWidth: MAX_WIDTH })}
					</p>

					<div className="grid gap-2 border-t pt-4">
						<Label htmlFor="girouette-display-width">{m.line_girouettes_form_dimensions_display_width()}</Label>
						<Input
							className="sm:w-40"
							id="girouette-display-width"
							type="number"
							inputMode="numeric"
							min={1}
							max={MAX_DISPLAY_WIDTH}
							step={1}
							value={displayWidth}
							placeholder={m.line_girouettes_form_dimensions_display_width_auto()}
							aria-invalid={!isDisplayWidthValid}
							onChange={(event) => setDisplayWidth(event.target.value)}
						/>
						<p className={isDisplayWidthValid ? "text-xs text-muted-foreground" : "text-xs text-destructive"}>
							{isDisplayWidthValid
								? m.line_girouettes_form_dimensions_display_width_help()
								: m.line_girouettes_form_dimensions_display_width_invalid({ max: MAX_DISPLAY_WIDTH })}
						</p>
					</div>

					<DialogFooter>
						<Button
							className="sm:mr-auto"
							type="button"
							variant="outline"
							onClick={resetMatrix}
							disabled={!isCustom || !isDisplayWidthValid}
						>
							{m.line_girouettes_form_dimensions_reset()}
						</Button>
						<Button type="button" variant="outline" onClick={() => setOpen(false)}>
							{m.line_girouettes_form_cancel()}
						</Button>
						<Button type="submit" variant="branding-default" disabled={!isMatrixValid || !isDisplayWidthValid}>
							{m.line_girouettes_form_dimensions_apply()}
						</Button>
					</DialogFooter>
				</form>
			</DialogContent>
		</Dialog>
	);
}
