import { useQuery } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import type { ReactNode } from "react";

import { GetLineQuery } from "~/api/lines";
import { GetNetworksQuery } from "~/api/networks";
import { getLineLabel } from "~/routes/_app/data/-components/lines/line-identity";
import { NetworkLogo } from "~/routes/_app/data/-components/network-logo";
import { cn } from "~/utils/cn";
import { DEFAULT_LINE_COLOR, DEFAULT_LINE_TEXT_COLOR } from "~/utils/line-colors";
import { type AnnouncementEmbed as Embed, embedToken } from "./embeds";

export type EmbedBehavior = {
	linkable?: boolean;
	onNavigate?: () => void;
};

type EmbedFrameProps = EmbedBehavior & {
	label: string;
	search: { "network-id": number } | { "line-id": number };
	children: ReactNode;
};

const embedClassName = "mx-0.5 inline-flex h-7 max-w-28 align-middle rounded-md";

function EmbedFrame({ label, search, linkable = true, onNavigate, children }: Readonly<EmbedFrameProps>) {
	if (!linkable) {
		return (
			<span aria-label={label} className={embedClassName} role="img" title={label}>
				{children}
			</span>
		);
	}

	return (
		<Link
			aria-label={label}
			className={cn(
				embedClassName,
				"no-underline! outline-none transition-opacity hover:opacity-80 focus-visible:ring-3 focus-visible:ring-ring/50",
			)}
			onClick={onNavigate}
			search={search}
			title={label}
			to="/"
		>
			{children}
		</Link>
	);
}

function EmbedPlaceholder() {
	return <span aria-hidden className={cn(embedClassName, "w-10 animate-pulse bg-muted")} />;
}

function NetworkEmbed({ id, ...behavior }: Readonly<{ id: number } & EmbedBehavior>) {
	const { data: networks, isPending } = useQuery(GetNetworksQuery);
	const network = networks?.find((network) => network.id === id);
	if (network === undefined) return isPending ? <EmbedPlaceholder /> : embedToken({ kind: "network", id });

	return (
		<EmbedFrame {...behavior} label={network.name} search={{ "network-id": network.id }}>
			{network.logoHref === null ? (
				<span
					className="flex items-center truncate rounded-md border px-1.5 text-sm font-semibold"
					style={network.color ? { borderColor: network.color, color: network.color } : undefined}
				>
					{network.name}
				</span>
			) : (
				<NetworkLogo className="h-full" network={network} />
			)}
		</EmbedFrame>
	);
}

function LineEmbed({ id, ...behavior }: Readonly<{ id: number } & EmbedBehavior>) {
	const { data: line, isPending } = useQuery({ ...GetLineQuery(id), retry: false });
	if (line === undefined) return isPending ? <EmbedPlaceholder /> : embedToken({ kind: "line", id });

	return (
		<EmbedFrame {...behavior} label={getLineLabel(line)} search={{ "line-id": line.id }}>
			{line.cartridgeHref ? (
				<img alt="" className="h-full max-w-full object-contain" src={line.cartridgeHref} />
			) : (
				<span
					className="flex min-w-7 items-center justify-center truncate rounded-md px-1.5 text-sm font-bold"
					style={{
						backgroundColor: line.color ? `#${line.color}` : DEFAULT_LINE_COLOR,
						color: line.textColor ? `#${line.textColor}` : DEFAULT_LINE_TEXT_COLOR,
					}}
				>
					{line.girouetteNumber ?? line.number}
				</span>
			)}
		</EmbedFrame>
	);
}

export function AnnouncementEmbed({ embed, ...behavior }: Readonly<{ embed: Embed } & EmbedBehavior>) {
	return embed.kind === "network" ? (
		<NetworkEmbed id={embed.id} {...behavior} />
	) : (
		<LineEmbed id={embed.id} {...behavior} />
	);
}
