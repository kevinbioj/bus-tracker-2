import { createFileRoute, Link } from "@tanstack/react-router";

import { GetNetworksQuery } from "~/api/networks";
import { GetRegionsQuery } from "~/api/regions";
import * as m from "~/paraglide/messages";
import { AdminPageHeader } from "../-components/admin-page-header";
import { EditorForm } from "./-components/editor-form";

export const Route = createFileRoute("/_app/admin/editors/new")({
	component: NewEditorPage,
	loader: async ({ context: { queryClient } }) => {
		await Promise.all([queryClient.ensureQueryData(GetRegionsQuery), queryClient.ensureQueryData(GetNetworksQuery)]);
	},
});

function NewEditorPage() {
	return (
		<>
			<AdminPageHeader backLink={<Link to="/admin/editors" />} title={m.admin_editors_new()} />
			<EditorForm />
		</>
	);
}
