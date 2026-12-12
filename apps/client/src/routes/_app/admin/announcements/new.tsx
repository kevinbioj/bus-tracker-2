import { createFileRoute, Link } from "@tanstack/react-router";

import * as m from "~/paraglide/messages";
import { AdminPageHeader } from "../-components/admin-page-header";
import { AnnouncementForm } from "./-components/announcement-form";

export const Route = createFileRoute("/_app/admin/announcements/new")({
	component: NewAnnouncementPage,
});

function NewAnnouncementPage() {
	return (
		<>
			<AdminPageHeader backLink={<Link to="/admin/announcements" />} title={m.admin_announcements_new()} />
			<AnnouncementForm />
		</>
	);
}
