import type { DataSourceStatus } from "@bus-tracker/contracts";
import dayjs from "dayjs";

import type { DataSourceRealtimeFeed, DataSourceStaticFeed } from "~/api/data-sources";
import { DataSourceStatusIcon } from "~/components/data-sources/data-source-status";
import * as m from "~/paraglide/messages";

type FeedHealthLineProps = {
	label: string;
	/** Omis pour un état neutre, ni bon ni mauvais. */
	status?: DataSourceStatus;
};

export function FeedHealthLine({ label, status }: Readonly<FeedHealthLineProps>) {
	return (
		<p className="flex items-center gap-1.5 text-xs">
			{status !== undefined && <DataSourceStatusIcon className="size-3.5" status={status} />}
			<span className={status === undefined || status === "OK" ? "text-muted-foreground" : "font-medium"}>{label}</span>
		</p>
	);
}

const formatSince = (since: string | undefined) => dayjs(since).format("LLL");

export function StaticFeedHealth({ health }: Readonly<Pick<DataSourceStaticFeed, "health">>) {
	if (health === undefined) return null;

	const { status, since } = health;
	if (status === "UNAVAILABLE") {
		return <FeedHealthLine label={m.data_sources_feed_unavailable({ date: formatSince(since) })} status="DOWN" />;
	}
	if (status === "EXPIRED") {
		return <FeedHealthLine label={m.data_sources_feed_expired({ date: dayjs(since).format("LL") })} status="DOWN" />;
	}
	if (status === "UPDATE_FAILED") {
		return <FeedHealthLine label={m.data_sources_feed_update_failed({ date: formatSince(since) })} status="DEGRADED" />;
	}
	return <FeedHealthLine label={m.data_sources_feed_ok()} status="OK" />;
}

export function RealtimeFeedHealth({ health }: Readonly<Pick<DataSourceRealtimeFeed, "health">>) {
	if (health === undefined) return null;

	const { status, since } = health;
	if (status === "UNAVAILABLE") {
		return <FeedHealthLine label={m.data_sources_feed_unavailable({ date: formatSince(since) })} status="DOWN" />;
	}
	if (status === "FROZEN") {
		return <FeedHealthLine label={m.data_sources_feed_frozen({ date: formatSince(since) })} status="DEGRADED" />;
	}
	if (status === "EMPTY") return <FeedHealthLine label={m.data_sources_feed_empty()} />;
	return <FeedHealthLine label={m.data_sources_feed_ok()} status="OK" />;
}
