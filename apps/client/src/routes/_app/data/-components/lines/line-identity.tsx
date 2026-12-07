import { Link } from "@tanstack/react-router";
import type { CSSProperties } from "react";

import type { Line } from "~/api/lines";
import type { Network } from "~/api/networks";
import * as m from "~/paraglide/messages";
import { subtitleLinkClassName } from "~/routes/_app/data/-components/data-page-header";

type LineIdentity = Pick<Line, "number" | "girouetteNumber">;

export function getLineLabel(line: LineIdentity) {
	return line.girouetteNumber ? line.number : m.network_lines_label({ lineNumber: line.number });
}

type LineSubtitleProps = {
	line: LineIdentity & Pick<Line, "id">;
	network: Pick<Network, "id" | "name">;
};

export function LineSubtitle({ line, network }: Readonly<LineSubtitleProps>) {
	return (
		<>
			<Link className={subtitleLinkClassName} params={{ lineId: String(line.id) }} to="/data/lines/$lineId">
				{getLineLabel(line)}
			</Link>
			{" · "}
			<Link
				className={subtitleLinkClassName}
				params={{ networkId: String(network.id) }}
				search={{ tab: "lines" }}
				to="/data/networks/$networkId"
			>
				{network.name}
			</Link>
		</>
	);
}

type LineMediaProps = {
	line: LineIdentity & { cartridgeHref: string | null; color: string | null; textColor: string | null };
	archived?: boolean;
};

const archivedMediaStyle: CSSProperties = {
	maskImage: "repeating-linear-gradient(-45deg, #000 0 5px, rgb(0 0 0 / 0.35) 5px 10px)",
};

export function LineMedia({ line, archived = false }: Readonly<LineMediaProps>) {
	return line.cartridgeHref ? (
		<img
			alt=""
			className="h-10 max-w-16 shrink-0 object-contain sm:h-12 sm:max-w-24"
			src={line.cartridgeHref}
			style={archived ? archivedMediaStyle : undefined}
		/>
	) : (
		<span
			aria-hidden="true"
			className="flex h-10 max-w-24 min-w-10 shrink-0 items-center justify-center rounded-md border bg-muted px-2 text-lg font-bold sm:h-12 sm:min-w-12"
			style={{
				...(line.color && {
					backgroundColor: `#${line.color}`,
					borderColor: `#${line.color}`,
					color: line.textColor ? `#${line.textColor}` : undefined,
				}),
				...(archived && archivedMediaStyle),
			}}
		>
			<span className="truncate">{line.girouetteNumber ?? line.number}</span>
		</span>
	);
}
