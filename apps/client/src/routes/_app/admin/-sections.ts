import { MegaphoneIcon, UsersIcon } from "lucide-react";

import * as m from "~/paraglide/messages";

export const adminSections = [
	{ to: "/admin/announcements", label: m.admin_section_announcements, icon: MegaphoneIcon },
	{ to: "/admin/editors", label: m.admin_section_editors, icon: UsersIcon },
] as const;
