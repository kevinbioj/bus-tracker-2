import { useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";

import { GetAdminAnnouncementQuery } from "~/api/admin/announcements";
import { notFoundOnHttp404 } from "~/api/not-found";
import * as m from "~/paraglide/messages";
import { AdminPageHeader } from "../-components/admin-page-header";
import { AnnouncementForm } from "./-components/announcement-form";

export const Route = createFileRoute("/_app/admin/announcements/$announcementId")({
	component: EditAnnouncementPage,
	loader: ({ context: { queryClient }, params: { announcementId } }) =>
		queryClient.ensureQueryData(GetAdminAnnouncementQuery(+announcementId)),
	onError: notFoundOnHttp404,
});

function EditAnnouncementPage() {
	const { announcementId } = Route.useParams();
	const { data: announcement } = useSuspenseQuery(GetAdminAnnouncementQuery(+announcementId));

	return (
		<>
			<AdminPageHeader backLink={<Link to="/admin/announcements" />} title={m.admin_announcements_edit()} />
			<AnnouncementForm key={announcement.id} announcement={announcement} />
		</>
	);
}
