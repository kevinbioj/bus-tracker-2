import { queryOptions } from "@tanstack/react-query";

import { client } from "~/api/client";
import type { DataSource } from "~/api/data-sources";
import { getLegacyEditorHeaders } from "~/api/editors";

export type AdminDataSource = DataSource & {
	/** Retirée des attributions publiques. */
	hidden: boolean;
	networks: { id: number; name: string }[];
};

export const GetAdminDataSourcesQuery = queryOptions({
	queryKey: ["admin", "data-sources"],
	queryFn: () => client.get("/admin/data-sources", { headers: getLegacyEditorHeaders() }).json<AdminDataSource[]>(),
	refetchInterval: 30_000,
});
