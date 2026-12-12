import { clsx } from "clsx";

import type { Announcement } from "~/api/announcements";
import * as m from "~/paraglide/messages";
import { announcementTypes } from "~/routes/_app/-components/announcements/announcement";

const descriptions: Record<Announcement["type"], () => string> = {
	INFO: m.admin_announcement_type_info_description,
	OUTAGE: m.admin_announcement_type_outage_description,
};

type AnnouncementTypeChoiceProps = {
	name: string;
	value: Announcement["type"];
	onChange: (value: Announcement["type"]) => void;
	"aria-labelledby"?: string;
};

export function AnnouncementTypeChoice({
	name,
	value,
	onChange,
	"aria-labelledby": ariaLabelledBy,
}: Readonly<AnnouncementTypeChoiceProps>) {
	return (
		<div aria-labelledby={ariaLabelledBy} className="grid grid-cols-2 gap-2" role="radiogroup">
			{(Object.keys(announcementTypes) as Announcement["type"][]).map((type) => {
				const { icon: Icon, label, tileClasses } = announcementTypes[type];
				return (
					<label
						className="flex cursor-pointer items-center gap-3 rounded-lg border p-3 transition-colors hover:bg-muted has-checked:border-branding has-checked:bg-branding/5 has-checked:ring-1 has-checked:ring-branding has-focus-visible:ring-3 has-focus-visible:ring-ring/50"
						key={type}
					>
						<input
							checked={value === type}
							className="sr-only"
							name={name}
							onChange={() => onChange(type)}
							type="radio"
							value={type}
						/>
						<span className={clsx("flex size-9 shrink-0 items-center justify-center rounded-md", tileClasses)}>
							<Icon className="size-5" />
						</span>
						<span className="grid min-w-0 gap-0.5">
							<span className="text-sm font-semibold">{label()}</span>
							<span className="text-xs text-muted-foreground">{descriptions[type]()}</span>
						</span>
					</label>
				);
			})}
		</div>
	);
}
