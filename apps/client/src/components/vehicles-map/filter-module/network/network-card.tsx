import type { Network } from "~/api/networks";
import {
	DataSourceStatusIcon,
	getDataSourceStatusLabel,
	useNetworkDataSourceIssue,
} from "~/components/data-sources/data-source-status";
import { FilterModuleListRow } from "~/components/vehicles-map/filter-module/list-row";
import { NetworkLogoTile } from "~/components/vehicles-map/filter-module/network/network-logo";

type FilterModuleNetworkCardProps = {
	network: Network;
	isFavorite: boolean;
	onClick: () => void;
	onToggleFavorite: () => void;
};

export function FilterModuleNetworkCard({
	network,
	isFavorite,
	onClick,
	onToggleFavorite,
}: Readonly<FilterModuleNetworkCardProps>) {
	const issue = useNetworkDataSourceIssue(network.id);
	const issueLabel = issue === undefined ? null : getDataSourceStatusLabel(issue);

	return (
		<FilterModuleListRow
			favoriteName={network.name}
			isFavorite={isFavorite}
			label={[network.name, network.authority, issueLabel].filter((part) => part !== null).join(", ")}
			onSelect={onClick}
			onToggleFavorite={onToggleFavorite}
		>
			<NetworkLogoTile className="h-10 w-16" network={network} />
			<span className="grid min-w-0 flex-1 gap-0.5">
				<span className="flex min-w-0 items-center gap-1.5">
					<span className="truncate text-sm font-semibold leading-tight">{network.name}</span>
					{issue !== undefined && (
						<span title={issueLabel ?? undefined}>
							<DataSourceStatusIcon className="size-3.5" status={issue} />
						</span>
					)}
				</span>
				{network.authority !== null && (
					<span className="truncate text-xs leading-tight text-muted-foreground">{network.authority}</span>
				)}
			</span>
		</FilterModuleListRow>
	);
}
