import { createFileRoute, redirect } from "@tanstack/react-router";

import { GetLineGirouettesQuery } from "~/api/girouettes";
import { GetLineQuery } from "~/api/lines";
import { GetNetworkQuery } from "~/api/networks";
import { notFoundOnHttp404 } from "~/api/not-found";
import { isActiveLine } from "~/utils/network-seo";
import { GirouettesPage } from "./-girouettes-page";

export const Route = createFileRoute("/_app/data/lines/$lineId/girouettes")({
	component: GirouettesPageRoute,
	loader: async ({ context: { queryClient }, params: { lineId } }) => {
		const line = await queryClient.ensureQueryData(GetLineQuery(+lineId));
		if (!isActiveLine(line)) throw redirect({ to: "/data/lines/$lineId", params: { lineId } });
		await Promise.all([
			queryClient.ensureQueryData(GetNetworkQuery(line.networkId, true)),
			queryClient.ensureQueryData(GetLineGirouettesQuery(+lineId)),
		]);
	},
	onError: notFoundOnHttp404,
});

function GirouettesPageRoute() {
	const { lineId } = Route.useParams();
	return <GirouettesPage lineId={+lineId} />;
}
