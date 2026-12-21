import { createHmac } from "node:crypto";
import { and, desc, eq, gt, lt, ne, sql } from "drizzle-orm";

import { z } from "zod";

import { schedulePeriodicTask } from "../../utils/periodic-task.js";
import { database } from "../database/database.js";
import { type VehicleEntity, vehicleReportsTable, vehiclesTable } from "../database/schema.js";
import { recordEdition } from "./edition-service.js";
import { isFeatureEnabled } from "./feature-flag-service.js";

const REPORT_WINDOW = sql`NOW() - INTERVAL '7 days'`;
const CONCORDANT_REPORTS_THRESHOLD = 2;

const reportHashSecret = process.env.REPORT_HASH_SECRET ?? "";
if (reportHashSecret === "") throw new Error("REPORT_HASH_SECRET must be set.");

export const vehicleReportSchema = z.object({
	field: z.literal("airConditioning"),
	value: z.enum(["PRESENT", "OUT_OF_SERVICE"]),
});

type VehicleReport = z.infer<typeof vehicleReportSchema>;

const isReportableVehicle = (vehicle: VehicleEntity) =>
	vehicle.airConditioning === "PRESENT" || vehicle.airConditioning === "OUT_OF_SERVICE";

const pendingReportsOf = (vehicleId: number, field: VehicleReport["field"]) =>
	and(
		eq(vehicleReportsTable.vehicleId, vehicleId),
		eq(vehicleReportsTable.field, field),
		eq(vehicleReportsTable.status, "PENDING"),
		gt(vehicleReportsTable.createdAt, REPORT_WINDOW),
	);

export async function findLastVehicleReport(vehicleId: number) {
	const [lastReport] = await database
		.select({
			field: vehicleReportsTable.field,
			value: vehicleReportsTable.value,
			reportedAt: vehicleReportsTable.createdAt,
		})
		.from(vehicleReportsTable)
		.where(eq(vehicleReportsTable.vehicleId, vehicleId))
		.orderBy(desc(vehicleReportsTable.createdAt))
		.limit(1);
	return lastReport;
}

/**
 * Enregistre le signalement d'un visiteur, désigné par une empreinte de son adresse IP. Dès que
 * `CONCORDANT_REPORTS_THRESHOLD` visiteurs concordent, la valeur est appliquée au véhicule et les
 * signalements contraires sont écartés.
 */
export async function recordVehicleReport(vehicle: VehicleEntity, { field, value }: VehicleReport, clientIp: string) {
	if (!(await isFeatureEnabled("air-conditioning"))) return { status: "disabled" as const };
	if (!isReportableVehicle(vehicle)) return { status: "ineligible" as const };

	const reporterHash = createHmac("sha256", reportHashSecret).update(clientIp).digest("hex");

	const [recentReport] = await database
		.select({ id: vehicleReportsTable.id })
		.from(vehicleReportsTable)
		.where(
			and(
				eq(vehicleReportsTable.vehicleId, vehicle.id),
				eq(vehicleReportsTable.field, field),
				eq(vehicleReportsTable.reporterHash, reporterHash),
				gt(vehicleReportsTable.createdAt, REPORT_WINDOW),
			),
		)
		.limit(1);
	if (recentReport !== undefined) return { status: "duplicate" as const };

	await database.insert(vehicleReportsTable).values({ vehicleId: vehicle.id, field, value, reporterHash });

	const concordantReports = await database
		.select({ reporterHash: vehicleReportsTable.reporterHash })
		.from(vehicleReportsTable)
		.where(and(pendingReportsOf(vehicle.id, field), eq(vehicleReportsTable.value, value)));

	const reportCount = new Set(concordantReports.map((report) => report.reporterHash)).size;
	const threshold = CONCORDANT_REPORTS_THRESHOLD;
	if (reportCount < threshold) return { status: "recorded" as const, reportCount, threshold };

	const appliedAt = Temporal.Now.instant();
	await database
		.update(vehicleReportsTable)
		.set({ status: "APPLIED", appliedAt })
		.where(and(pendingReportsOf(vehicle.id, field), eq(vehicleReportsTable.value, value)));
	await database
		.update(vehicleReportsTable)
		.set({ status: "IGNORED", appliedAt })
		.where(and(pendingReportsOf(vehicle.id, field), ne(vehicleReportsTable.value, value)));

	if (vehicle.airConditioning !== value) {
		await database.update(vehiclesTable).set({ airConditioning: value }).where(eq(vehiclesTable.id, vehicle.id));
		await recordEdition(null, { networkId: vehicle.networkId, vehicleId: vehicle.id }, [
			{ field, oldValue: vehicle.airConditioning, newValue: value, source: "community_report", reportCount },
		]);
	}

	return { status: "applied" as const, reportCount, threshold };
}

async function sweepExpiredVehicleReports() {
	const deletedReports = await database
		.delete(vehicleReportsTable)
		.where(lt(vehicleReportsTable.createdAt, REPORT_WINDOW))
		.returning({ id: vehicleReportsTable.id });

	console.log("► Swept %d expired vehicle reports.", deletedReports.length);
}

export async function startVehicleReportCleanup() {
	await sweepExpiredVehicleReports();
	schedulePeriodicTask("sweep expired vehicle reports", sweepExpiredVehicleReports, { intervalMs: 60 * 60_000 });
}
