import { useSuspenseQuery } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import dayjs from "dayjs";
import { SearchIcon } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import { useDebounceValue } from "usehooks-ts";
import { GetNetworkQuery } from "~/api/networks";

import { Input } from "~/components/ui/input";
import * as m from "~/paraglide/messages";
import { getLineLabel } from "~/routes/_app/data/-components/lines/line-identity";
import { scrollBackToStickyToolbar } from "~/routes/_app/data/-components/networks/sticky-toolbar";
import { searchLines } from "~/utils/line-search";

type NetworkLinesProps = {
	networkId: number;
};

export function NetworkLines({ networkId }: Readonly<NetworkLinesProps>) {
	const { data: network } = useSuspenseQuery(GetNetworkQuery(networkId, true));

	const [searchQuery, setSearchQuery] = useState("");
	const [debouncedSearchQuery] = useDebounceValue(searchQuery, 200);

	const sortedLines = useMemo(
		() =>
			network.lines
				.filter((line) => line.archivedAt === null || dayjs().isBefore(line.archivedAt))
				.toSorted((a, b) => {
					const sortOrderDiff = (a.sortOrder ?? network.lines.length) - (b.sortOrder ?? network.lines.length);
					return sortOrderDiff || a.number.localeCompare(b.number, undefined, { numeric: true });
				}),
		[network],
	);

	// Une recherche active réordonne les lignes par pertinence, sinon l'ordre du réseau est conservé.
	const displayedLines = useMemo(
		() => searchLines(sortedLines, debouncedSearchQuery),
		[sortedLines, debouncedSearchQuery],
	);

	const stickyRef = useRef<HTMLDivElement>(null);
	const previousSearchQuery = useRef(debouncedSearchQuery);
	useEffect(() => {
		if (previousSearchQuery.current === debouncedSearchQuery) return;
		previousSearchQuery.current = debouncedSearchQuery;
		scrollBackToStickyToolbar(stickyRef.current);
	}, [debouncedSearchQuery]);

	return (
		<div>
			<div className="sticky top-(--header-height) z-10 bg-background py-2" ref={stickyRef}>
				<div className="relative">
					<SearchIcon className="absolute left-3 top-1/2 -translate-y-1/2 size-4 text-muted-foreground pointer-events-none" />
					<Input
						aria-label={m.network_lines_search_placeholder()}
						className="pl-9"
						placeholder={m.network_lines_search_placeholder()}
						value={searchQuery}
						onChange={(e) => setSearchQuery(e.target.value)}
					/>
				</div>
			</div>
			<p aria-live="polite" className="sr-only">
				{debouncedSearchQuery.trim() === ""
					? ""
					: displayedLines.length === 0
						? m.network_lines_search_empty()
						: m.network_lines_search_count({ count: displayedLines.length })}
			</p>
			{displayedLines.length === 0 ? (
				<p className="text-muted-foreground text-sm text-center py-8">{m.network_lines_search_empty()}</p>
			) : (
				<ul className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-2">
					{displayedLines.map((line) => {
						const lineLabel = getLineLabel(line);
						const vehicleCount = m.network_online_vehicle_count({ count: line.onlineVehicleCount ?? 0 });

						return (
							<li key={line.id}>
								<Link
									aria-label={`${lineLabel}, ${vehicleCount}`}
									to="/data/lines/$lineId"
									params={{ lineId: String(line.id) }}
									className="h-14 border flex items-center gap-1 rounded-lg hover:brightness-90 active:translate-y-px transition-all"
									style={{
										backgroundColor: line.color ?? undefined,
										color: line.textColor ?? undefined,
									}}
								>
									<div aria-hidden="true" className="p-1 h-full max-w-32 shrink-0 flex items-center justify-center">
										{line.cartridgeHref ? (
											<img className="object-contain h-full" src={line.cartridgeHref} alt="" />
										) : (
											<span className="font-bold min-w-12 text-center text-lg">
												{line.girouetteNumber ?? line.number}
											</span>
										)}
									</div>
									<div className="flex-1 min-w-0">
										<p className="font-bold truncate">{lineLabel}</p>
										<div className="flex items-center gap-1.5 text-sm">{vehicleCount}</div>
									</div>
								</Link>
							</li>
						);
					})}
				</ul>
			)}
		</div>
	);
}
