import { useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { ActivityIcon } from "lucide-react";
import { parseAsString, useQueryState } from "nuqs";
import { useMemo } from "react";

import { type AdminDataSource, GetAdminDataSourcesQuery } from "~/api/admin/data-sources";
import { SearchBar } from "~/components/search-bar";
import { Accordion } from "~/components/ui/accordion";
import * as m from "~/paraglide/messages";
import { filterItems, type SearchField } from "~/utils/search";
import { AdminListEmpty, AdminListNoResults, adminListClassName } from "../-components/admin-list";
import { AdminPageHeader } from "../-components/admin-page-header";
import { AdminDataSourceItem } from "./-components/admin-data-source-item";

const DATA_SOURCE_FIELDS: ReadonlyArray<SearchField<AdminDataSource>> = [
	{ pick: ({ networks }) => networks.map(({ name }) => name).join(" "), weight: 1 },
	{ pick: ({ networkRefs }) => networkRefs.join(" "), weight: 1 },
	{ pick: ({ providerId, sourceId }) => `${providerId} ${sourceId}`, weight: 1 },
];

export const Route = createFileRoute("/_app/admin/data-sources/")({
	component: AdminDataSourcesPage,
	loader: ({ context: { queryClient } }) => queryClient.ensureQueryData(GetAdminDataSourcesQuery),
});

function AdminDataSourcesPage() {
	const { data: dataSources } = useSuspenseQuery(GetAdminDataSourcesQuery);
	const [searchQuery, setSearchQuery] = useQueryState("q", parseAsString.withDefault(""));

	const sections = useMemo(() => {
		const matching = new Set(
			searchQuery.trim() === ""
				? dataSources
				: filterItems(dataSources, searchQuery, DATA_SOURCE_FIELDS, { allowFuzzy: false }),
		);
		// Filtrées depuis la liste d'origine : l'ordre de gravité prime sur celui de pertinence.
		const withStatus = (status: AdminDataSource["health"]["status"]) =>
			dataSources.filter((dataSource) => dataSource.health.status === status && matching.has(dataSource));

		return [
			{ key: "down", title: m.admin_data_sources_down, items: withStatus("DOWN") },
			{ key: "degraded", title: m.admin_data_sources_degraded, items: withStatus("DEGRADED") },
			{ key: "pending", title: m.admin_data_sources_pending, items: withStatus(null) },
			{ key: "ok", title: m.admin_data_sources_ok, items: withStatus("OK") },
		].filter(({ items }) => items.length > 0);
	}, [dataSources, searchQuery]);

	return (
		<>
			<AdminPageHeader title={m.admin_section_data_sources()} />
			{dataSources.length === 0 ? (
				<AdminListEmpty icon={<ActivityIcon className="size-5" />}>{m.attributions_empty()}</AdminListEmpty>
			) : (
				<>
					<div className="mb-4">
						<SearchBar
							onQueryChange={(value) => setSearchQuery(value.length > 0 ? value : null)}
							placeholder={m.admin_data_sources_search()}
							query={searchQuery}
						/>
					</div>
					{sections.length === 0 && <AdminListNoResults>{m.admin_data_sources_search_empty()}</AdminListNoResults>}
					<div className="flex flex-col gap-6">
						{sections.map(({ key, title, items }) => (
							<section className="flex flex-col gap-2" key={key}>
								<h2 className="px-1 text-xs font-semibold tracking-wider text-muted-foreground uppercase">
									{title()} <span className="tabular-nums">({items.length})</span>
								</h2>
								<Accordion className={adminListClassName} multiple>
									{items.map((dataSource) => (
										<AdminDataSourceItem dataSource={dataSource} key={dataSource.id} />
									))}
								</Accordion>
							</section>
						))}
					</div>
				</>
			)}
		</>
	);
}
