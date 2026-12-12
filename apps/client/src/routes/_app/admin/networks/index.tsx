import { useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { parseAsString, useQueryState } from "nuqs";
import { type ReactNode, useMemo } from "react";
import { z } from "zod";

import { GetNetworksQuery } from "~/api/networks";
import { GetRegionsQuery } from "~/api/regions";
import { SearchBar } from "~/components/search-bar";
import * as m from "~/paraglide/messages";
import { groupNetworksByRegion } from "~/utils/group-networks-by-region";
import { searchNetworks } from "~/utils/network-search";
import { AdminPageHeader } from "../-components/admin-page-header";
import { AdminNetworkGrid, AdminRegionGrid } from "./-components/admin-network-cards";

const searchSchema = z.object({
	region: z.coerce.number().int().positive().optional().catch(undefined),
});

export const Route = createFileRoute("/_app/admin/networks/")({
	component: AdminNetworksPage,
	validateSearch: searchSchema,
	loader: async ({ context: { queryClient } }) => {
		await Promise.all([queryClient.ensureQueryData(GetRegionsQuery), queryClient.ensureQueryData(GetNetworksQuery)]);
	},
});

function AdminNetworksPage() {
	const regionId = Route.useSearch({ select: (search) => search.region });
	const [searchQuery, setSearchQuery] = useQueryState("q", parseAsString.withDefault(""));
	const { data: regions } = useSuspenseQuery(GetRegionsQuery);
	const { data: networks } = useSuspenseQuery(GetNetworksQuery);

	const trimmedQuery = searchQuery.trim();
	const { regions: regionGroups, others } = useMemo(
		() => groupNetworksByRegion(networks, regions),
		[networks, regions],
	);
	const results = useMemo(
		() => (trimmedQuery === "" ? [] : searchNetworks(networks, trimmedQuery)),
		[networks, trimmedQuery],
	);
	const regionGroup = regionGroups.find(({ region }) => region.id === regionId);

	return (
		<>
			<AdminPageHeader
				backLink={regionGroup === undefined ? undefined : <Link search={{}} to="/admin/networks" />}
				title={regionGroup?.title ?? m.admin_section_networks()}
			/>
			<div className="mb-4">
				<SearchBar
					onQueryChange={(value) => setSearchQuery(value.length > 0 ? value : null)}
					placeholder={m.admin_network_picker_search()}
					query={searchQuery}
				/>
			</div>
			{trimmedQuery !== "" ? (
				results.length === 0 ? (
					<p className="py-8 text-center text-sm text-muted-foreground">{m.admin_network_picker_empty()}</p>
				) : (
					<AdminNetworkGrid networks={results} />
				)
			) : regionGroup !== undefined ? (
				<AdminNetworkGrid networks={regionGroup.networks} />
			) : (
				<div className="flex flex-col gap-6">
					{regionGroups.length > 0 && (
						<AdminNetworksSection title={m.map_network_regions()}>
							<AdminRegionGrid groups={regionGroups} />
						</AdminNetworksSection>
					)}
					{others.length > 0 && (
						<AdminNetworksSection title={m.map_network_other()}>
							<AdminNetworkGrid networks={others} />
						</AdminNetworksSection>
					)}
				</div>
			)}
		</>
	);
}

function AdminNetworksSection({ title, children }: Readonly<{ title: string; children: ReactNode }>) {
	return (
		<section className="flex flex-col gap-2">
			<h2 className="px-1 text-xs font-semibold tracking-wider text-muted-foreground uppercase">{title}</h2>
			{children}
		</section>
	);
}
