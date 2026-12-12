import { useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";

import { GetAdminEditorQuery } from "~/api/admin/editors";
import { GetNetworksQuery } from "~/api/networks";
import { notFoundOnHttp404 } from "~/api/not-found";
import { GetRegionsQuery } from "~/api/regions";
import { AdminPageHeader } from "../-components/admin-page-header";
import { EditorForm } from "./-components/editor-form";

export const Route = createFileRoute("/_app/admin/editors/$editorId")({
	component: EditEditorPage,
	loader: async ({ context: { queryClient }, params: { editorId } }) => {
		await Promise.all([
			queryClient.ensureQueryData(GetAdminEditorQuery(+editorId)),
			queryClient.ensureQueryData(GetRegionsQuery),
			queryClient.ensureQueryData(GetNetworksQuery),
		]);
	},
	onError: notFoundOnHttp404,
});

function EditEditorPage() {
	const { editorId } = Route.useParams();
	const { data: editor } = useSuspenseQuery(GetAdminEditorQuery(+editorId));

	return (
		<>
			<AdminPageHeader backLink={<Link to="/admin/editors" />} title={editor.username} />
			<EditorForm key={editor.id} editor={editor} />
		</>
	);
}
