import { createFileRoute, redirect } from "@tanstack/react-router";

import { adminSections } from "./-sections";

export const Route = createFileRoute("/_app/admin/")({
	beforeLoad: () => {
		throw redirect({ to: adminSections[0].to, replace: true });
	},
});
