import { TrashIcon } from "lucide-react";
import { type ReactElement, type ReactNode, useId, useMemo, useState } from "react";

import { Button } from "~/components/ui/button";
import { Checkbox } from "~/components/ui/checkbox";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";
import { ConfirmDialog } from "./confirm-dialog";

export const adminListClassName = "divide-y overflow-hidden rounded-lg border bg-card";

export const adminScrollListClassName = "min-h-0 divide-y overflow-y-auto overscroll-contain rounded-lg border bg-card";

export const adminListItemClassName =
	"flex items-center gap-3 px-3 py-2.5 transition-colors outline-none hover:bg-muted focus-visible:bg-muted";

export const adminSelectableLinkClassName = "flex min-w-0 flex-1 items-center gap-3 py-2.5 pr-3 pl-3 outline-none";

export function AdminListEmpty({ icon, children }: Readonly<{ icon: ReactNode; children: ReactNode }>) {
	return (
		<div className="flex flex-col items-center gap-3 rounded-lg border px-6 py-12 text-center">
			<span className="flex size-12 items-center justify-center rounded-full bg-muted text-muted-foreground">
				{icon}
			</span>
			<p className="text-sm text-muted-foreground">{children}</p>
		</div>
	);
}

export function AdminListNoResults({ children }: Readonly<{ children: ReactNode }>) {
	return <p className="py-8 text-center text-sm text-muted-foreground">{children}</p>;
}

export type AdminSelection = ReturnType<typeof useAdminSelection>;

export function useAdminSelection(existingIds: readonly number[]) {
	const [selected, setSelected] = useState<ReadonlySet<number>>(() => new Set());

	const selectedIds = useMemo(() => existingIds.filter((id) => selected.has(id)), [existingIds, selected]);

	const update = (ids: readonly number[], checked: boolean) =>
		setSelected((previous) => {
			const next = new Set(previous);
			for (const id of ids) {
				if (checked) next.add(id);
				else next.delete(id);
			}
			return next;
		});

	return {
		selectedIds,
		isSelected: (id: number) => selected.has(id),
		update,
		clear: () => setSelected(new Set()),
	};
}

type AdminSelectionBarProps = {
	selection: AdminSelection;
	visibleIds: readonly number[];
	selectedLabel: (count: number) => string;
	confirmTitle: (count: number) => string;
	confirmDescription: (count: number) => string;
	pending: boolean;
	onDelete: (ids: number[]) => void;
};

export function AdminSelectionBar({
	selection,
	visibleIds,
	selectedLabel,
	confirmTitle,
	confirmDescription,
	pending,
	onDelete,
}: Readonly<AdminSelectionBarProps>) {
	const id = useId();
	const { selectedIds } = selection;
	const count = selectedIds.length;
	const visibleSelectedCount = visibleIds.filter(selection.isSelected).length;
	const allVisibleSelected = visibleIds.length > 0 && visibleSelectedCount === visibleIds.length;

	return (
		<div className="mb-2 flex min-h-8 shrink-0 items-center gap-3 pl-[calc(0.75rem+1px)]">
			<Checkbox
				checked={allVisibleSelected}
				disabled={visibleIds.length === 0}
				id={id}
				indeterminate={visibleSelectedCount > 0 && !allVisibleSelected}
				onCheckedChange={(checked) => selection.update(visibleIds, checked)}
			/>
			<label className="min-w-0 truncate text-sm text-muted-foreground select-none" htmlFor={id}>
				{count === 0 ? m.admin_select_all() : selectedLabel(count)}
			</label>
			{count > 0 && (
				<ConfirmDialog
					confirmLabel={m.admin_delete_selected()}
					description={confirmDescription(count)}
					destructive
					onConfirm={() => onDelete(selectedIds)}
					pending={pending}
					title={confirmTitle(count)}
					trigger={
						<Button className="ml-auto" disabled={pending} size="sm" variant="destructive">
							<TrashIcon />
							{m.admin_delete_selected()}
						</Button>
					}
				/>
			)}
		</div>
	);
}

type AdminSelectableItemProps = {
	label: string;
	selected: boolean;
	onSelectedChange: (selected: boolean) => void;
	children: ReactElement;
};

export function AdminSelectableItem({
	label,
	selected,
	onSelectedChange,
	children,
}: Readonly<AdminSelectableItemProps>) {
	return (
		<li
			className={cn(
				"flex items-center transition-colors hover:bg-muted has-[a:focus-visible]:bg-muted",
				selected && "bg-branding/5",
			)}
		>
			<span className="flex items-center self-stretch pl-3">
				<Checkbox aria-label={label} checked={selected} onCheckedChange={onSelectedChange} />
			</span>
			{children}
		</li>
	);
}
