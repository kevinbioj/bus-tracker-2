import { Accordion as AccordionPrimitive } from "@base-ui/react/accordion";
import dayjs from "dayjs";
import { EyeIcon } from "lucide-react";

import type { Announcement } from "~/api/announcements";
import { SettingSection } from "~/components/setting-blocks";
import { Button } from "~/components/ui/button";
import { Dialog, DialogTrigger } from "~/components/ui/dialog";
import * as m from "~/paraglide/messages";
import { AnnouncementItem, getAnnouncementDate } from "~/routes/_app/-components/announcements/announcement";
import { AnnouncementsDialogContent } from "~/routes/_app/-components/announcements/announcements-dialog-content";

type AnnouncementPreviewDialogProps = {
	announcement: Omit<Announcement, "createdAt" | "updatedAt"> & Partial<Pick<Announcement, "createdAt" | "updatedAt">>;
};

export function AnnouncementPreviewDialog({ announcement }: Readonly<AnnouncementPreviewDialogProps>) {
	const now = dayjs().toISOString();
	const preview: Announcement = {
		...announcement,
		publishedAt: announcement.publishedAt ?? now,
		createdAt: announcement.createdAt ?? now,
		updatedAt: announcement.updatedAt ?? now,
	};

	return (
		<Dialog>
			<DialogTrigger
				render={
					<Button type="button" variant="outline">
						<EyeIcon />
						{m.admin_announcement_preview()}
					</Button>
				}
			/>
			<AnnouncementsDialogContent>
				<AccordionPrimitive.Root
					className="flex min-h-0 flex-col gap-4 overflow-y-auto overscroll-contain p-3"
					defaultValue={[preview.id]}
					multiple
				>
					<SettingSection title={getAnnouncementDate(preview).format("MMMM YYYY")}>
						<AnnouncementItem announcement={preview} linkable={false} unread />
					</SettingSection>
				</AccordionPrimitive.Root>
			</AnnouncementsDialogContent>
		</Dialog>
	);
}
