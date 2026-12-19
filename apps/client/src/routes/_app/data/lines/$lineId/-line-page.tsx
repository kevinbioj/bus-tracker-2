import { useSuspenseQuery } from "@tanstack/react-query";
import { Link, useParams, useSearch } from "@tanstack/react-router";
import { RectangleEllipsisIcon } from "lucide-react";

import { GetLineQuery, GetLineVehicleAssignmentsQuery } from "~/api/lines";
import { GetNetworkQuery } from "~/api/networks";
import { NoIndex } from "~/components/seo";
import { useEditor } from "~/hooks/use-editor";
import * as m from "~/paraglide/messages";
import { DataPageAction, subtitleLinkClassName } from "~/routes/_app/data/-components/data-page-header";
import { DataPageLayout } from "~/routes/_app/data/-components/data-page-layout";
import { type DayLinkProps, DayStrip } from "~/routes/_app/data/-components/day-strip";
import { getLineLabel, LineMedia } from "~/routes/_app/data/-components/lines/line-identity";
import { LineVehiclesTimeline } from "~/routes/_app/data/-components/lines/line-vehicles-timeline";
import { ViewOnMapButton } from "~/routes/_app/data/-components/view-on-map-button";
import { canManageNetwork } from "~/utils/editor-permissions";
import { getNetworkLabel, isActiveLine } from "~/utils/network-seo";
import { dayjsTz } from "~/utils/timezone";
import { getLineVehicleAssignmentsDate } from "./-vehicle-assignments-date";

function LineDayLink({ date, ...props }: DayLinkProps) {
	return <Link from="/data/lines/$lineId/" search={(prev) => ({ ...prev, date })} to="." {...props} />;
}

export function LinePage() {
	const { lineId } = useParams({ from: "/_app/data/lines/$lineId/" });
	// Lu depuis le match (et non via nuqs) pour rester aligné sur ce que le loader a préchargé :
	// la location du routeur change dès le clic, avant que les données du nouveau mois soient en cache.
	const { date } = useSearch({ from: "/_app/data/lines/$lineId/" });

	const { data: line } = useSuspenseQuery(GetLineQuery(+lineId));
	const { data: network } = useSuspenseQuery(GetNetworkQuery(line.networkId, true));
	const { editor } = useEditor();

	const isActive = isActiveLine(line);
	const isNetworkEditor = canManageNetwork(editor, line.networkId);
	const lineLabel = getLineLabel(line);
	const networkLabel = getNetworkLabel(network);

	const selectedDate = getLineVehicleAssignmentsDate(line, date);

	const { data: assignments } = useSuspenseQuery(GetLineVehicleAssignmentsQuery(line.id, selectedDate));

	return (
		<DataPageLayout
			actions={
				isActive ? (
					<>
						<ViewOnMapButton search={{ "line-id": line.id }} />
						{isNetworkEditor && (
							<DataPageAction
								icon={RectangleEllipsisIcon}
								label={m.network_lines_girouettes_action()}
								link={<Link params={{ lineId }} to="/data/lines/$lineId/girouettes" />}
							/>
						)}
					</>
				) : undefined
			}
			back={{
				label: m.data_back_to_network({ networkName: network.name }),
				link: (
					<Link params={{ networkId: String(network.id) }} search={{ tab: "lines" }} to="/data/networks/$networkId" />
				),
			}}
			heading={getLineLabel(line)}
			media={<LineMedia archived={!isActive} line={line} />}
			subtitle={
				<>
					<Link
						className={subtitleLinkClassName}
						params={{ networkId: String(network.id) }}
						search={{ tab: "lines" }}
						to="/data/networks/$networkId"
					>
						{network.name}
					</Link>
					{line.archivedAt !== null && !isActive && (
						<>
							{" · "}
							{m.network_line_archived_at({ date: dayjsTz(line.archivedAt, network.timezone).format("L") })}
						</>
					)}
				</>
			}
			description={m.page_description_line({ lineLabel, network: networkLabel })}
			title={m.page_title_line_data({ lineLabel, network: networkLabel })}
		>
			<NoIndex />
			<section>
				<DayStrip
					activeDays={assignments.activeDays}
					activeMonths={line.activeMonths}
					DayLink={LineDayLink}
					selectedDate={selectedDate}
				/>

				<LineVehiclesTimeline date={selectedDate} lineId={line.id} />
			</section>
		</DataPageLayout>
	);
}
