import { join } from "node:path";

import { type StationRecord, Stop } from "../../model/stop.js";
import { type CsvRecord, readCsv } from "../../utils/csv-reader.js";
import { copyString, createInterner } from "../../utils/strings.js";

import type { ImportGtfsOptions } from "../import-gtfs.js";

type StopRecord = CsvRecord<
	"stop_id" | "stop_name" | "stop_lat" | "stop_lon",
	"location_type" | "platform_code" | "stop_code" | "stop_timezone" | "parent_station" | "wheelchair_boarding"
>;

/** `wheelchair_boarding` : 1 accessible, 2 non accessible, vide ou 0 inconnu (hérité pour un quai). */
function parseWheelchairBoarding(value: string | undefined) {
	if (value === "1") return true;
	if (value === "2") return false;
	return undefined;
}

export async function importStops(gtfsDirectory: string, { importAllStops, mapStopId }: ImportGtfsOptions) {
	const stops = new Map<string, Stop>();
	/** Indexées par identifiant *brut*, comme `parent_station` les référence. */
	const stations = new Map<string, StationRecord>();

	// Les chaînes de fuseau sont internées : des milliers d'arrêts d'un même pays partagent
	// ainsi une seule instance au lieu d'une copie par ligne CSV.
	const internTimeZone = createInterner();
	const internText = createInterner();

	// Indexées par identifiant *brut* : `parent_station` référence les identifiants d'origine,
	// avant application de `mapStopId`.
	const stationTimeZones = new Map<string, string>();
	const stationWheelchairBoardings = new Map<string, boolean>();
	// La station parente peut apparaître après ses enfants : l'héritage est résolu après la passe.
	const pendingInheritance: { stop: Stop; parentId: string }[] = [];
	// Quais de chaque station, indexés par identifiant *brut* : la station peut, elle aussi,
	// apparaître après eux.
	const platformsByStation = new Map<string, Stop[]>();

	await readCsv<StopRecord>(join(gtfsDirectory, "stops.txt"), (stopRecord) => {
		const timeZone = stopRecord.stop_timezone ? internTimeZone(stopRecord.stop_timezone) : undefined;

		// Les stations (location_type = 1) sont enregistrées même lorsqu'elles sont écartées
		// du résultat, car leurs enfants peuvent hériter de leur fuseau et de leur identité.
		if (timeZone !== undefined) {
			stationTimeZones.set(stopRecord.stop_id, timeZone);
		}

		const wheelchairBoarding = parseWheelchairBoarding(stopRecord.wheelchair_boarding);
		if (stopRecord.location_type === "1" && wheelchairBoarding !== undefined) {
			stationWheelchairBoardings.set(stopRecord.stop_id, wheelchairBoarding);
		}

		if (stopRecord.location_type === "1") {
			const stationId = copyString(stopRecord.stop_id);
			stations.set(stationId, {
				id: stationId,
				name: internText(stopRecord.stop_name),
				latitude: +stopRecord.stop_lat,
				longitude: +stopRecord.stop_lon,
			});
		}

		const isPlatform =
			stopRecord.location_type === undefined || stopRecord.location_type === "" || stopRecord.location_type === "0";

		if (!importAllStops && !isPlatform) {
			return;
		}

		const stop = new Stop(
			copyString(mapStopId?.(stopRecord.stop_id) ?? stopRecord.stop_id),
			internText(stopRecord.stop_name),
			+stopRecord.stop_lat,
			+stopRecord.stop_lon,
			stopRecord.platform_code ? internText(stopRecord.platform_code) : undefined,
			timeZone,
			stopRecord.parent_station ? internText(stopRecord.parent_station) : undefined,
			wheelchairBoarding,
			stopRecord.stop_code ? copyString(stopRecord.stop_code) : undefined,
		);

		if ((timeZone === undefined || wheelchairBoarding === undefined) && stopRecord.parent_station) {
			pendingInheritance.push({ stop, parentId: stopRecord.parent_station });
		}

		if (isPlatform && stopRecord.parent_station) {
			const platforms = platformsByStation.get(stopRecord.parent_station);
			if (platforms !== undefined) {
				platforms.push(stop);
			} else {
				platformsByStation.set(stopRecord.parent_station, [stop]);
			}
		}

		stops.set(stop.id, stop);
	});

	for (const { stop, parentId } of pendingInheritance) {
		stop.timeZone ??= stationTimeZones.get(parentId);
		stop.wheelchairBoarding ??= stationWheelchairBoardings.get(parentId);
	}

	for (const [stationId, platforms] of platformsByStation) {
		const station = stations.get(stationId);
		if (station !== undefined) station.platforms = platforms;
	}

	return { stops, stations };
}
