import { useQuery } from "@tanstack/react-query";
import { ArrowLeftIcon, BusFrontIcon, ChevronRightIcon } from "lucide-react";
import { useMemo, useState } from "react";

import { GetNetworkQuery, GetNetworksQuery, type Network } from "~/api/networks";
import { embedToken } from "~/components/rich-content/embeds";
import { Button } from "~/components/ui/button";
import { Input } from "~/components/ui/input";
import { Popover, PopoverContent, PopoverTrigger } from "~/components/ui/popover";
import { LinePictogram } from "~/components/vehicles-map/departure-row";
import * as m from "~/paraglide/messages";
import { NetworkLogo } from "~/routes/_app/data/-components/network-logo";
import { searchNetworks } from "~/utils/network-search";
import { isActiveLine } from "~/utils/network-seo";

const menuItemClassName =
	"flex w-full items-center gap-2 rounded-md px-2 py-1.5 text-left text-sm outline-none hover:bg-muted focus-visible:bg-muted";

type EmbedInsertMenuProps = {
	network?: Network;
	onInsert: (text: string) => void;
};

export function EmbedInsertMenu({ network, onInsert }: Readonly<EmbedInsertMenuProps>) {
	const [open, setOpen] = useState(false);
	const [selectedNetwork, setSelectedNetwork] = useState<Network | null>(network ?? null);

	const insert = (text: string) => {
		onInsert(text);
		setOpen(false);
	};

	return (
		<Popover
			onOpenChange={(nextOpen) => {
				if (nextOpen) setSelectedNetwork(network ?? null);
				setOpen(nextOpen);
			}}
			open={open}
		>
			<PopoverTrigger
				render={
					<Button
						aria-label={m.admin_embed_insert()}
						size="icon-sm"
						title={m.admin_embed_insert()}
						type="button"
						variant="ghost"
					>
						<BusFrontIcon className="size-4" />
					</Button>
				}
			/>
			<PopoverContent align="start" className="w-80 gap-2 p-2">
				{selectedNetwork === null ? (
					<NetworkStep onSelect={setSelectedNetwork} />
				) : (
					<LineStep network={selectedNetwork} onBack={() => setSelectedNetwork(null)} onInsert={insert} />
				)}
			</PopoverContent>
		</Popover>
	);
}

function NetworkStep({ onSelect }: Readonly<{ onSelect: (network: Network) => void }>) {
	const { data: networks = [] } = useQuery(GetNetworksQuery);
	const [query, setQuery] = useState("");
	const results = useMemo(() => searchNetworks(networks, query.trim()), [networks, query]);

	return (
		<>
			<Input
				aria-label={m.admin_network_picker_search()}
				autoFocus
				onChange={(event) => setQuery(event.target.value)}
				placeholder={m.admin_network_picker_search()}
				type="search"
				value={query}
			/>
			<ul className="max-h-72 overflow-y-auto overscroll-contain">
				{results.length === 0 && (
					<li className="px-2 py-4 text-center text-sm text-muted-foreground">{m.admin_network_picker_empty()}</li>
				)}
				{results.map((network) => (
					<li key={network.id}>
						<button className={menuItemClassName} onClick={() => onSelect(network)} type="button">
							<span className="min-w-0 flex-1 truncate">{network.name}</span>
							<ChevronRightIcon className="size-4 shrink-0 text-muted-foreground" />
						</button>
					</li>
				))}
			</ul>
		</>
	);
}

type LineStepProps = {
	network: Network;
	onBack: () => void;
	onInsert: (text: string) => void;
};

function LineStep({ network, onBack, onInsert }: Readonly<LineStepProps>) {
	const { data: details, isPending, isPlaceholderData } = useQuery(GetNetworkQuery(network.id, true));
	const lines = details?.id === network.id ? details.lines.filter(isActiveLine) : [];

	return (
		<>
			<div className="flex items-center gap-1">
				<Button
					aria-label={m.admin_back()}
					onClick={onBack}
					size="icon-sm"
					title={m.admin_back()}
					type="button"
					variant="ghost"
				>
					<ArrowLeftIcon className="size-4" />
				</Button>
				<span className="min-w-0 flex-1 truncate text-sm font-semibold">{network.name}</span>
			</div>
			<button
				className={menuItemClassName}
				onClick={() => onInsert(embedToken({ kind: "network", id: network.id }))}
				type="button"
			>
				<NetworkLogo className="h-7" network={network} />
				<span className="min-w-0 flex-1 truncate">{m.admin_embed_network_logo()}</span>
			</button>
			<p className="px-2 pt-1 text-xs font-semibold tracking-wide text-muted-foreground uppercase">
				{m.admin_embed_lines()}
			</p>
			{isPending || isPlaceholderData ? (
				<div className="h-20 animate-pulse rounded-md bg-muted" />
			) : lines.length === 0 ? (
				<p className="px-2 py-2 text-sm text-muted-foreground">{m.admin_embed_no_lines()}</p>
			) : (
				<ul className="flex max-h-60 flex-wrap gap-1 overflow-y-auto overscroll-contain p-0.5">
					{lines.map((line) => (
						<li className="min-w-0 max-w-full" key={line.id}>
							<button
								className="flex max-w-full rounded-md p-1 outline-none hover:bg-muted focus-visible:bg-muted focus-visible:ring-2 focus-visible:ring-ring/50"
								onClick={() => onInsert(embedToken({ kind: "line", id: line.id }))}
								title={line.number}
								type="button"
							>
								<LinePictogram line={line} />
							</button>
						</li>
					))}
				</ul>
			)}
		</>
	);
}
