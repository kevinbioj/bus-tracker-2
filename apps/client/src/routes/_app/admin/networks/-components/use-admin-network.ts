import { useSuspenseQuery } from "@tanstack/react-query";
import { notFound } from "@tanstack/react-router";

import { GetNetworksQuery } from "~/api/networks";

export function useAdminNetwork(networkId: number) {
	const { data: networks } = useSuspenseQuery(GetNetworksQuery);
	const network = networks.find(({ id }) => id === networkId);
	if (network === undefined) throw notFound();
	return network;
}
