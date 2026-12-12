import { queryOptions } from "@tanstack/react-query";

import { client } from "~/api/client";

export type NetworkNote = {
	id: number;
	title: string;
	content: string | null;
	updatedAt: string;
};

export const networkNotesKey = (networkId: number) => ["networks", networkId, "notes"] as const;

export const GetNetworkNotesQuery = (networkId: number) =>
	queryOptions({
		queryKey: networkNotesKey(networkId),
		queryFn: () => client.get(`/networks/${networkId}/notes`).json<NetworkNote[]>(),
		staleTime: 300_000,
	});
