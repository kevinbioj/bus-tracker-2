import { combineDataSourceStatuses } from "@bus-tracker/contracts";
import { useQuery } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { DatabaseIcon } from "lucide-react";
import type { ReactElement } from "react";

import { GetNetworkDataSourcesQuery } from "~/api/data-sources";
import { DataSourceStatusIcon, getDataSourceStatusLabel } from "~/components/data-sources/data-source-status";
import { Button } from "~/components/ui/button";
import { Dialog, DialogClose, DialogContent, DialogHeader, DialogTitle, DialogTrigger } from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";
import { DataSourceItem } from "~/routes/_app/-components/attributions/data-source-item";

type NetworkDataSourcesDialogProps = {
	networkId: number;
	trigger?: ReactElement;
};

/**
 * Sources alimentant le réseau, ouvertes depuis l'en-tête. Le bouton reste absent tant qu'aucune
 * source n'est connue : tous les réseaux ne proviennent pas d'un provider qui les déclare.
 */
export function NetworkDataSourcesDialog({ networkId, trigger }: Readonly<NetworkDataSourcesDialogProps>) {
	const { data: dataSources } = useQuery(GetNetworkDataSourcesQuery(networkId));

	if (dataSources === undefined || dataSources.length === 0) return null;

	const status = combineDataSourceStatuses(dataSources.map(({ health }) => health.status));
	const statusLabel = status === null ? null : getDataSourceStatusLabel(status);
	const label =
		statusLabel === null ? m.network_data_sources_title() : `${m.network_data_sources_title()} – ${statusLabel}`;

	return (
		<Dialog>
			<DialogTrigger
				render={
					trigger ?? (
						<Button aria-label={label} className="relative" size="icon" title={label} variant="outline">
							<DatabaseIcon aria-hidden="true" />
							{status !== null && (
								<span className="absolute -top-1.5 -right-1.5 rounded-full bg-background p-px">
									<DataSourceStatusIcon className="size-3.5" status={status} />
								</span>
							)}
						</Button>
					)
				}
			/>
			{/* Seule la liste défile : le titre et le bouton de fermeture restent atteignables, ce qui
			    compte surtout sur mobile où la fenêtre occupe toute la largeur. */}
			<DialogContent
				aria-describedby={undefined}
				className="max-h-[95dvh] grid-rows-[auto_minmax(0,1fr)_auto] overflow-hidden"
			>
				<DialogHeader className="pr-8">
					<DialogTitle>{m.network_data_sources_title()}</DialogTitle>
					{status !== null && (
						<p className="flex items-center gap-1.5 text-sm">
							<DataSourceStatusIcon status={status} />
							{statusLabel}
						</p>
					)}
				</DialogHeader>
				<div className="space-y-2 overflow-y-auto overscroll-contain">
					{dataSources.map((dataSource) => (
						<DataSourceItem dataSource={dataSource} key={dataSource.id} withHealth />
					))}
				</div>
				<p className="text-sm text-muted-foreground">
					<DialogClose nativeButton={false} render={<Link to="/attributions">{m.attributions_see_all()}</Link>} />
				</p>
			</DialogContent>
		</Dialog>
	);
}
