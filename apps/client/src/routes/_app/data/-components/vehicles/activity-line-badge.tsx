import type { Line } from "~/api/lines";

function lineNumberTextSize(number: string) {
	if (number.length > 12) return "text-sm";
	if (number.length > 8) return "text-lg";
	return "text-2xl";
}

type ActivityLineBadgeProps = {
	line?: Pick<Line, "number" | "cartridgeHref" | "textColor">;
};

export function ActivityLineBadge({ line }: Readonly<ActivityLineBadgeProps>) {
	return (
		<>
			<div aria-hidden="true" className="flex items-center justify-center h-full min-w-12 shrink-0 overflow-hidden">
				{line?.cartridgeHref ? (
					<img className="h-full max-h-12 max-w-16 object-contain" alt="" src={line.cartridgeHref} />
				) : (
					<p
						className={`font-bold text-center leading-tight wrap-break-words line-clamp-2 ${lineNumberTextSize(line?.number ?? "")}`}
					>
						{line?.number}
					</p>
				)}
			</div>
			<div
				className="border-l mx-2"
				style={{
					borderColor: line?.textColor ? `#${line.textColor}` : undefined,
				}}
			/>
		</>
	);
}

export const activityLineStyle = (line?: Pick<Line, "color" | "textColor">) => ({
	backgroundColor: line?.color ? `#${line.color}` : undefined,
	color: line?.textColor ? `#${line.textColor}` : undefined,
});
