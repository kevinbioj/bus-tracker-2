import type { Network } from "~/api/networks";
import type { Region } from "~/api/regions";
import { getRegionName } from "~/utils/region-name";

export type RegionGroup<N extends Network = Network> = {
	region: Region;
	title: string;
	networks: N[];
};

export function groupNetworksByRegion<N extends Network>(networks: N[], regions: Region[]) {
	const groups = Map.groupBy(networks, (network) => network.regionId ?? -1);
	const regionGroups = regions.flatMap((region): RegionGroup<N>[] => {
		const regionNetworks = groups.get(region.id);
		return regionNetworks === undefined ? [] : [{ region, title: getRegionName(region), networks: regionNetworks }];
	});
	return { regions: regionGroups, others: groups.get(-1) ?? [] };
}
