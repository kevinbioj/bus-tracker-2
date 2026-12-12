import { useQuery } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { ChevronRightIcon, ShieldIcon } from "lucide-react";

import { GetEditorSelf } from "~/api/editors";
import { SettingLabel, settingIconClasses } from "~/components/setting-blocks";
import { DialogClose } from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";
import { isAdmin } from "~/utils/editor-permissions";

export function AdminAccess() {
	const { data: editor } = useQuery(GetEditorSelf);
	if (!isAdmin(editor)) return null;

	return (
		<DialogClose
			nativeButton={false}
			render={
				<Link
					className="flex items-center gap-3 py-2.5 pr-3 pl-3 transition-colors outline-none hover:bg-muted focus-visible:bg-muted"
					to="/admin"
				/>
			}
		>
			<span className="min-w-0 flex-1">
				<SettingLabel
					description={m.settings_admin_description()}
					icon={<ShieldIcon className={settingIconClasses} />}
					label={m.settings_admin_label()}
				/>
			</span>
			<ChevronRightIcon className="size-4 shrink-0 text-muted-foreground" />
		</DialogClose>
	);
}
