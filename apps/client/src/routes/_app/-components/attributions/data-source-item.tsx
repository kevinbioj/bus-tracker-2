import dayjs from "dayjs";
import { ExternalLinkIcon, LockIcon, RadioTowerIcon, ScaleIcon, TableIcon } from "lucide-react";

import type { DataSource, DataSourceRealtimeEntityType } from "~/api/data-sources";
import { Link } from "~/components/ui/link";
import * as m from "~/paraglide/messages";
import {
	FeedHealthLine,
	RealtimeFeedHealth,
	StaticFeedHealth,
} from "~/routes/_app/-components/attributions/feed-health";
import { FeedLink } from "~/routes/_app/-components/attributions/feed-link";
import { cn } from "~/utils/cn";

type DataSourceItemProps = {
	dataSource: DataSource;
	/** Affiche l'état de chaque flux. */
	withHealth?: boolean;
};

function getEntityTypeLabel(entityType: DataSourceRealtimeEntityType) {
	if (entityType === "TRIP_UPDATES") return m.attributions_entity_trip_updates();
	if (entityType === "TRIP_MODIFICATIONS") return m.attributions_entity_trip_modifications();
	if (entityType === "SERVICE_ALERTS") return m.attributions_entity_service_alerts();
	return m.attributions_entity_vehicle_positions();
}

export function DataSourceItem({ dataSource, withHealth = false }: Readonly<DataSourceItemProps>) {
	const { staticFeed, realtimeFeeds, license } = dataSource;
	const { interruptedSince } = dataSource.health;
	// Une fois la collecte interrompue, le dernier état connu des flux ne dit plus rien du présent.
	const withFeedHealth = withHealth && interruptedSince === null;
	const lastModified = staticFeed.lastModified !== null ? dayjs(staticFeed.lastModified) : null;

	return (
		<div className="rounded-lg border border-foreground/10 p-3 space-y-3">
			<div className="flex flex-wrap items-center gap-2">
				<span className="font-mono text-xs text-muted-foreground">
					{dataSource.providerId} / {dataSource.sourceId}
				</span>
				{dataSource.authenticated && (
					<span
						className="inline-flex items-center gap-1 rounded-full bg-muted px-2 py-0.5 text-xs text-muted-foreground"
						title={m.attributions_authenticated()}
					>
						<LockIcon aria-hidden className="size-3" />
						{m.attributions_authenticated()}
					</span>
				)}
				{license !== null && (
					<span
						className="inline-flex items-center gap-1 rounded-full bg-muted px-2 py-0.5 text-xs text-muted-foreground"
						title={m.attributions_license()}
					>
						<ScaleIcon aria-label={m.attributions_license()} className="size-3" />
						{license.url === undefined ? (
							license.name
						) : (
							<Link
								className="inline-flex items-center gap-1 underline decoration-dotted underline-offset-2"
								external
								href={license.url}
								rel="noreferrer"
								target="_blank"
							>
								{license.name}
								<ExternalLinkIcon aria-hidden className="size-3 shrink-0" />
							</Link>
						)}
					</span>
				)}
			</div>

			{withHealth && interruptedSince !== null && (
				<FeedHealthLine
					label={m.data_sources_interrupted({ date: dayjs(interruptedSince).format("LLL") })}
					status="DOWN"
				/>
			)}

			<div className="space-y-1">
				<h4 className="flex items-center gap-1.5 text-sm font-semibold">
					<TableIcon aria-hidden className="size-4 text-muted-foreground" />
					{m.attributions_static_feed()}
				</h4>
				<div className="text-sm">
					<FeedLink href={staticFeed.href} />
					{lastModified?.isValid() && (
						<p className="text-xs text-muted-foreground">
							{m.attributions_last_modified({ date: lastModified.format("LL") })}
						</p>
					)}
					{withFeedHealth && <StaticFeedHealth health={staticFeed.health} />}
				</div>
			</div>

			<div className="space-y-1">
				<h4 className="flex items-center gap-1.5 text-sm font-semibold">
					<RadioTowerIcon aria-hidden className="size-4 text-muted-foreground" />
					{m.attributions_realtime_feeds()}
				</h4>
				{realtimeFeeds.length === 0 ? (
					<p className="text-sm text-muted-foreground italic">{m.attributions_no_realtime()}</p>
				) : (
					<ul className={cn("text-sm", withFeedHealth ? "space-y-2" : "space-y-1")}>
						{realtimeFeeds.map((realtimeFeed) => (
							<li className="flex flex-wrap items-center gap-x-2 gap-y-1" key={realtimeFeed.href}>
								<FeedLink href={realtimeFeed.href} />
								{realtimeFeed.entityTypes?.map((entityType) => (
									<span className="rounded-full bg-primary/15 px-2 py-0.5 text-xs whitespace-nowrap" key={entityType}>
										{getEntityTypeLabel(entityType)}
									</span>
								))}
								{withFeedHealth && (
									<div className="basis-full">
										<RealtimeFeedHealth health={realtimeFeed.health} />
									</div>
								)}
							</li>
						))}
					</ul>
				)}
			</div>
		</div>
	);
}
