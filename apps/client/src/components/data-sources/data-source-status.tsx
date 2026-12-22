import type { DataSourceStatus } from "@bus-tracker/contracts";
import { useQuery } from "@tanstack/react-query";
import { CircleCheckIcon, CircleXIcon, TriangleAlertIcon } from "lucide-react";

import { GetDataSourceIssuesQuery } from "~/api/data-sources";
import * as m from "~/paraglide/messages";
import { cn } from "~/utils/cn";

const statusIcons = { OK: CircleCheckIcon, DEGRADED: TriangleAlertIcon, DOWN: CircleXIcon } as const;

const statusIconClasses = {
	OK: "text-green-600 dark:text-green-500",
	DEGRADED: "text-amber-600 dark:text-amber-400",
	DOWN: "text-red-600 dark:text-red-400",
} as const;

export function getDataSourceStatusLabel(status: DataSourceStatus) {
	if (status === "OK") return m.data_sources_status_ok();
	if (status === "DEGRADED") return m.data_sources_status_degraded();
	return m.data_sources_status_down();
}

type DataSourceStatusIconProps = {
	status: DataSourceStatus;
	className?: string;
};

/** Décorative : le libellé de l'état est à porter par l'élément qui l'accompagne. */
export function DataSourceStatusIcon({ status, className }: Readonly<DataSourceStatusIconProps>) {
	const Icon = statusIcons[status];
	return <Icon aria-hidden="true" className={cn("size-4 shrink-0", statusIconClasses[status], className)} />;
}

/** Problème touchant les sources du réseau, `undefined` si tout va bien ou si leur état est inconnu. */
export function useNetworkDataSourceIssue(networkId: number | undefined) {
	const { data: issues } = useQuery(GetDataSourceIssuesQuery);
	return issues?.find((issue) => issue.networkId === networkId)?.status;
}
