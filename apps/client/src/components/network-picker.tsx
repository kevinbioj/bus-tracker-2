import { Accordion as AccordionPrimitive } from "@base-ui/react/accordion";
import { useSuspenseQuery } from "@tanstack/react-query";
import { ChevronDownIcon } from "lucide-react";
import { useId, useMemo, useState } from "react";

import { GetNetworksQuery, type Network } from "~/api/networks";
import { GetRegionsQuery } from "~/api/regions";
import { SearchBar } from "~/components/search-bar";
import { Checkbox } from "~/components/ui/checkbox";
import * as m from "~/paraglide/messages";
import { NetworkLogo } from "~/routes/_app/data/-components/network-logo";
import { cardClassName, cardListClassName } from "~/routes/_app/data/-networks-list/card-list";
import { pickPreviewNetworks } from "~/routes/_app/data/-networks-list/region-card";
import { cn } from "~/utils/cn";
import { groupNetworksByRegion } from "~/utils/group-networks-by-region";
import { searchNetworks } from "~/utils/network-search";

type NetworkGroup = {
	key: string;
	title: string;
	networks: Network[];
	visibleNetworks: Network[];
};

type NetworkPickerProps = {
	value: number[];
	onChange: (value: number[]) => void;
};

export function NetworkPicker({ value, onChange }: Readonly<NetworkPickerProps>) {
	const { data: regions } = useSuspenseQuery(GetRegionsQuery);
	const { data: networks } = useSuspenseQuery(GetNetworksQuery);
	const [searchQuery, setSearchQuery] = useState("");
	const [openGroups, setOpenGroups] = useState<string[]>([]);

	const selectedIds = useMemo(() => new Set(value), [value]);
	const trimmedQuery = searchQuery.trim();

	const groups = useMemo<NetworkGroup[]>(() => {
		const matchingIds =
			trimmedQuery === "" ? null : new Set(searchNetworks(networks, trimmedQuery).map(({ id }) => id));
		const filter = (list: Network[]) => (matchingIds === null ? list : list.filter(({ id }) => matchingIds.has(id)));

		const { regions: regionGroups, others } = groupNetworksByRegion(networks, regions);
		return [
			...regionGroups.map(({ region, title, networks }) => ({
				key: `${region.id}`,
				title,
				networks,
				visibleNetworks: filter(networks),
			})),
			...(others.length > 0
				? [{ key: "others", title: m.map_network_other(), networks: others, visibleNetworks: filter(others) }]
				: []),
		].filter((group) => group.visibleNetworks.length > 0);
	}, [networks, regions, trimmedQuery]);

	const toggleNetwork = (networkId: number, checked: boolean) =>
		onChange(checked ? [...value, networkId] : value.filter((id) => id !== networkId));

	const toggleGroup = (group: NetworkGroup) => {
		const groupIds = group.visibleNetworks.map(({ id }) => id);
		if (groupIds.every((id) => selectedIds.has(id))) {
			const groupIdSet = new Set(groupIds);
			onChange(value.filter((id) => !groupIdSet.has(id)));
		} else {
			onChange([...value, ...groupIds.filter((id) => !selectedIds.has(id))]);
		}
	};

	return (
		<div className="grid gap-3">
			<div className="flex items-center gap-3">
				<div className="min-w-0 flex-1">
					<SearchBar onQueryChange={setSearchQuery} placeholder={m.admin_network_picker_search()} query={searchQuery} />
				</div>
				<span className="shrink-0 text-xs text-muted-foreground">
					{m.admin_network_picker_selected({ count: value.length })}
				</span>
			</div>
			{groups.length === 0 ? (
				<p className="py-8 text-center text-sm text-muted-foreground">{m.admin_network_picker_empty()}</p>
			) : (
				<AccordionPrimitive.Root
					className="flex flex-col gap-2"
					multiple
					onValueChange={(groupKeys) => setOpenGroups(groupKeys as string[])}
					value={trimmedQuery === "" ? openGroups : groups.map(({ key }) => key)}
				>
					{groups.map((group) => (
						<RegionItem
							group={group}
							key={group.key}
							onToggleGroup={() => toggleGroup(group)}
							onToggleNetwork={toggleNetwork}
							selectedIds={selectedIds}
						/>
					))}
				</AccordionPrimitive.Root>
			)}
		</div>
	);
}

type RegionItemProps = {
	group: NetworkGroup;
	selectedIds: Set<number>;
	onToggleGroup: () => void;
	onToggleNetwork: (networkId: number, checked: boolean) => void;
};

function RegionItem({ group, selectedIds, onToggleGroup, onToggleNetwork }: Readonly<RegionItemProps>) {
	const selectedCount = group.networks.filter(({ id }) => selectedIds.has(id)).length;
	const visibleSelectedCount = group.visibleNetworks.filter(({ id }) => selectedIds.has(id)).length;
	const allVisibleSelected = visibleSelectedCount === group.visibleNetworks.length;
	const previewNetworks = pickPreviewNetworks(group.networks);

	return (
		<AccordionPrimitive.Item className="overflow-hidden rounded-lg border bg-card" value={group.key}>
			<AccordionPrimitive.Header className="flex items-center gap-3 pl-3 transition-colors hover:bg-muted has-focus-visible:bg-muted">
				<Checkbox
					aria-label={m.admin_network_picker_select_region({ region: group.title })}
					checked={allVisibleSelected}
					indeterminate={visibleSelectedCount > 0 && !allVisibleSelected}
					onCheckedChange={onToggleGroup}
				/>
				<AccordionPrimitive.Trigger className="group/region flex min-h-14 min-w-0 flex-1 items-center gap-3 py-2 pr-3 text-left outline-none sm:min-h-16">
					<span className="grid min-w-0 flex-1 gap-0.5">
						<span className="line-clamp-2 font-semibold leading-tight">{group.title}</span>
						<span className="truncate text-xs leading-tight text-muted-foreground">
							{m.map_region_network_count({ count: group.networks.length })}
						</span>
					</span>
					<span aria-hidden="true" className="hidden shrink-0 items-center gap-1 sm:flex">
						{previewNetworks.map((network) => (
							<NetworkLogo className="h-8 w-12" key={network.id} network={network} />
						))}
					</span>
					{selectedCount > 0 && (
						<span className="shrink-0 rounded-full bg-branding/10 px-2 py-0.5 text-xs font-medium text-branding tabular-nums dark:text-branding-foreground">
							{selectedCount}/{group.networks.length}
						</span>
					)}
					<ChevronDownIcon className="size-4 shrink-0 text-muted-foreground transition-transform group-aria-expanded/region:rotate-180" />
				</AccordionPrimitive.Trigger>
			</AccordionPrimitive.Header>
			<AccordionPrimitive.Panel className="border-t bg-muted/30 p-2">
				<ul className={cn(cardListClassName, "sm:grid-cols-2 lg:grid-cols-3")}>
					{group.visibleNetworks.map((network) => (
						<li key={network.id}>
							<SelectableNetworkCard
								checked={selectedIds.has(network.id)}
								network={network}
								onCheckedChange={(checked) => onToggleNetwork(network.id, checked)}
							/>
						</li>
					))}
				</ul>
			</AccordionPrimitive.Panel>
		</AccordionPrimitive.Item>
	);
}

type SelectableNetworkCardProps = {
	network: Network;
	checked: boolean;
	onCheckedChange: (checked: boolean) => void;
};

function SelectableNetworkCard({ network, checked, onCheckedChange }: Readonly<SelectableNetworkCardProps>) {
	const id = useId();

	return (
		<div
			className={cn(
				cardClassName,
				"relative flex h-14 items-center gap-3 pr-3 pl-2 has-focus-visible:ring-3 has-focus-visible:ring-branding/50 sm:h-16",
				checked && "bg-branding/5 sm:border-branding",
			)}
		>
			<NetworkLogo className="h-10 w-16 sm:h-11 sm:w-18" network={network} />
			<label className="grid min-w-0 flex-1 cursor-pointer gap-0.5 after:absolute after:inset-0" htmlFor={id}>
				<span className="truncate font-semibold leading-tight">{network.name}</span>
				{network.authority !== null && (
					<span className="truncate text-xs leading-tight text-muted-foreground">{network.authority}</span>
				)}
			</label>
			<Checkbox checked={checked} className="z-10" id={id} onCheckedChange={onCheckedChange} />
		</div>
	);
}
