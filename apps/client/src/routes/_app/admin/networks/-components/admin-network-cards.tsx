import { Link } from "@tanstack/react-router";
import { ChevronRightIcon } from "lucide-react";

import type { Network } from "~/api/networks";
import * as m from "~/paraglide/messages";
import { NetworkLogo } from "~/routes/_app/data/-components/network-logo";
import { cardClassName, cardListClassName } from "~/routes/_app/data/-networks-list/card-list";
import { pickPreviewNetworks } from "~/routes/_app/data/-networks-list/region-card";
import { cn } from "~/utils/cn";
import type { RegionGroup } from "~/utils/group-networks-by-region";

export function AdminNetworkGrid({ networks }: Readonly<{ networks: Network[] }>) {
	return (
		<ul className={cn(cardListClassName, "sm:grid-cols-2 lg:grid-cols-3")}>
			{networks.map((network) => (
				<li key={network.id}>
					<Link
						className={cn(cardClassName, "flex h-14 items-center gap-3 pr-3 pl-2 sm:h-16")}
						params={{ networkId: String(network.id) }}
						to="/admin/networks/$networkId"
					>
						<NetworkLogo className="h-10 w-16 sm:h-11 sm:w-18" network={network} />
						<span className="grid min-w-0 flex-1 gap-0.5">
							<span className="truncate font-semibold leading-tight">{network.name}</span>
							{network.authority !== null && (
								<span className="truncate text-xs leading-tight text-muted-foreground">{network.authority}</span>
							)}
						</span>
						<ChevronRightIcon aria-hidden="true" className="size-4 shrink-0 text-muted-foreground" />
					</Link>
				</li>
			))}
		</ul>
	);
}

export function AdminRegionGrid({ groups }: Readonly<{ groups: RegionGroup[] }>) {
	return (
		<ul className={cn(cardListClassName, "md:grid-cols-2 xl:grid-cols-3")}>
			{groups.map((group) => {
				const networkCount = m.map_region_network_count({ count: group.networks.length });
				return (
					<li key={group.region.id}>
						<Link
							aria-label={`${group.title}, ${networkCount}`}
							className={cn(cardClassName, "flex h-full min-h-14 items-center gap-3 px-3 py-2 sm:min-h-16")}
							search={{ region: group.region.id }}
							to="/admin/networks"
						>
							<span aria-hidden="true" className="grid min-w-0 flex-1 gap-0.5">
								<span className="line-clamp-2 font-semibold leading-tight">{group.title}</span>
								<span className="truncate text-xs leading-tight text-muted-foreground">{networkCount}</span>
							</span>
							<span aria-hidden="true" className="flex shrink-0 items-center gap-1">
								{pickPreviewNetworks(group.networks).map((network) => (
									<NetworkLogo className="h-7 w-10 sm:h-8 sm:w-12" key={network.id} network={network} />
								))}
							</span>
							<ChevronRightIcon aria-hidden="true" className="size-4 shrink-0 text-muted-foreground" />
						</Link>
					</li>
				);
			})}
		</ul>
	);
}
