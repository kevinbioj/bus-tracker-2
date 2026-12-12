import { createFileRoute, Link } from "@tanstack/react-router";

import { GetNetworksQuery } from "~/api/networks";
import * as m from "~/paraglide/messages";
import { AdminPageHeader } from "../../../-components/admin-page-header";
import { NetworkNoteForm } from "../../-components/network-note-form";
import { useAdminNetwork } from "../../-components/use-admin-network";

export const Route = createFileRoute("/_app/admin/networks/$networkId/notes/new")({
	component: NewNetworkNotePage,
	loader: ({ context: { queryClient } }) => queryClient.ensureQueryData(GetNetworksQuery),
});

function NewNetworkNotePage() {
	const { networkId } = Route.useParams();
	const network = useAdminNetwork(+networkId);

	return (
		<>
			<AdminPageHeader
				backLink={<Link params={{ networkId }} to="/admin/networks/$networkId" />}
				title={`${m.admin_network_notes_new()} – ${network.name}`}
			/>
			<NetworkNoteForm network={network} />
		</>
	);
}
