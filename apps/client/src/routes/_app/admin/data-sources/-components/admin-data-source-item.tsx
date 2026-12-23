import { CircleHelpIcon, EyeOffIcon, RadioTowerIcon, TableIcon } from "lucide-react";
import type { ReactNode } from "react";

import type { AdminDataSource } from "~/api/admin/data-sources";
import type { DataSourceRealtimeFeed } from "~/api/data-sources";
import { DataSourceStatusIcon, getDataSourceStatusLabel } from "~/components/data-sources/data-source-status";
import { AccordionContent, AccordionItem, AccordionTrigger } from "~/components/ui/accordion";
import * as m from "~/paraglide/messages";
import { DataSourceItem, getEntityTypeLabel } from "~/routes/_app/-components/attributions/data-source-item";
import {
	InterruptedHealth,
	RealtimeFeedHealth,
	StaticFeedHealth,
} from "~/routes/_app/-components/attributions/feed-health";
import { StatusBadge } from "../../-components/status-badge";

const MAX_DISPLAYED_NETWORKS = 3;

function formatNetworks({ networks, networkRefs }: AdminDataSource) {
	const names = networks.length > 0 ? networks.map(({ name }) => name) : networkRefs;
	if (names.length === 0) return m.admin_data_sources_no_network();
	const hiddenCount = names.length - MAX_DISPLAYED_NETWORKS;
	const displayed = names.slice(0, MAX_DISPLAYED_NETWORKS).join(", ");
	return hiddenCount > 0 ? `${displayed} +${hiddenCount}` : displayed;
}

/** Contenu du flux ou, faute d'en avoir déjà lu un, la fin de son URL. */
function getFeedName({ href, entityTypes }: DataSourceRealtimeFeed) {
	if (entityTypes !== undefined && entityTypes.length > 0) return entityTypes.map(getEntityTypeLabel).join(", ");
	return (
		href
			.split("?")[0]
			.split("/")
			.findLast((part) => part !== "") ?? href
	);
}

function DataSourceProblem({ icon, name, children }: Readonly<{ icon: ReactNode; name: string; children: ReactNode }>) {
	return (
		<span className="flex flex-wrap items-center gap-x-1.5 gap-y-0.5 text-xs">
			{icon}
			<span className="break-all text-muted-foreground">{name}</span>
			{children}
		</span>
	);
}

function DataSourceProblems({ dataSource }: Readonly<{ dataSource: AdminDataSource }>) {
	const { health, staticFeed, realtimeFeeds } = dataSource;
	if (health.interruptedSince !== null) return <InterruptedHealth since={health.interruptedSince} />;

	const failingFeeds = realtimeFeeds.filter(
		(feed) => feed.health?.status === "UNAVAILABLE" || feed.health?.status === "FROZEN",
	);
	return (
		<>
			{staticFeed.health !== undefined && staticFeed.health.status !== "OK" && (
				<DataSourceProblem icon={<TableIcon className="size-3.5 text-muted-foreground" />} name="GTFS">
					<StaticFeedHealth health={staticFeed.health} />
				</DataSourceProblem>
			)}
			{failingFeeds.map((feed) => (
				<DataSourceProblem
					icon={<RadioTowerIcon className="size-3.5 text-muted-foreground" />}
					key={feed.href}
					name={getFeedName(feed)}
				>
					<RealtimeFeedHealth health={feed.health} />
				</DataSourceProblem>
			))}
		</>
	);
}

export function AdminDataSourceItem({ dataSource }: Readonly<{ dataSource: AdminDataSource }>) {
	const { status } = dataSource.health;
	const statusLabel = status === null ? m.admin_data_sources_pending() : getDataSourceStatusLabel(status);

	return (
		<AccordionItem value={dataSource.id}>
			<AccordionTrigger className="items-center gap-3 px-3 hover:bg-muted hover:no-underline">
				<span className="shrink-0" title={statusLabel}>
					{status === null ? (
						<CircleHelpIcon aria-hidden="true" className="size-5 text-muted-foreground" />
					) : (
						<DataSourceStatusIcon className="size-5" status={status} />
					)}
					<span className="sr-only">{statusLabel}</span>
				</span>
				<span className="grid min-w-0 flex-1 gap-0.5">
					<span className="flex min-w-0 flex-wrap items-baseline gap-x-2">
						<span className="text-sm font-medium">{formatNetworks(dataSource)}</span>
						<span className="font-mono text-xs font-normal text-muted-foreground">
							{dataSource.providerId} / {dataSource.sourceId}
						</span>
					</span>
					<DataSourceProblems dataSource={dataSource} />
				</span>
				{dataSource.hidden && (
					<StatusBadge tone="neutral">
						<EyeOffIcon aria-hidden="true" className="mr-1 inline size-3" />
						{m.admin_data_sources_hidden()}
					</StatusBadge>
				)}
			</AccordionTrigger>
			<AccordionContent className="px-3">
				<DataSourceItem dataSource={dataSource} withHealth />
			</AccordionContent>
		</AccordionItem>
	);
}
