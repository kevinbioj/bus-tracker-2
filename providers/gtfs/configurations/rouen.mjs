import { LICENCE_OUVERTE_2 } from "./shared/licenses.mjs";

// const tcarSchedulableLineIds = ["06", "45", "46", "47", "48", "49", "50", "60", "89"];
// biome-ignore format: keep it one-liner is good
const tniOperatedLineIds = ['06', '13', '14', '27', '28', '33', '35', '36', '37', '38', '42', '44', '45', '46', '47', '48', '49', '50', '51', '60', '89'];
const isTniVehicle = (id) => (id >= 421 && id <= 435) || (id >= 670 && id <= 685) || (id >= 734 && id <= 736);

const stripAgencyPrefix = (id) => id.replace(/^(TCAR|TAE|TNI):/, "");

/**
 * Course non honorée : aucun véhicule ne lui est attitré, et elle est partie depuis au moins
 * 5 minutes. Observé à Rouen, où le flux renvoie parfois du temps réel sur des courses que
 * plus aucun bus n'assure : passé ce délai, ce temps réel est jugé fantaisiste, et le passage
 * affiché comme « potentiellement supprimé ».
 */
const UNHONORED_DEPARTED_SINCE_MS = 5 * 60 * 1000;
/** Âge maximal d'une position GPS reçue pour retenir un véhicule comme attitré à la course. */
const ASSIGNED_VEHICLE_MAX_POSITION_AGE_MS = 5 * 60 * 1000;

const TAE_VOITURE_PREFIX_2_LINE = new Map([
	["1", "A"],
	["2", "B"],
	["3", "C"],
	["4", "F9"],
	["6", "F"],
	["7", "G"],
	["9", "I"],
	["8", "SCO"],
]);

const isPotentiallyCanceled = ({ journey, nowMs }) => {
	// Seules certaines lignes sont éligibles à cette "auto-détection"
	if (["TCAR", "TAE"].every((prefix) => !journey.trip.block?.startsWith(prefix))) return false;

	// Un véhicule est attitré à la course (descripteur temps réel, ou position GPS récente) :
	// elle est honorée.
	if (journey.vehicleDescriptor !== undefined) return false;
	if (
		journey.lastVehiclePositionAtMs !== undefined &&
		nowMs - journey.lastVehiclePositionAtMs <= ASSIGNED_VEHICLE_MAX_POSITION_AGE_MS
	)
		return false;

	// Partie depuis au moins 5 minutes sans véhicule : la course n'est vraisemblablement pas
	// honorée. Jugé sur le départ temps réel, à défaut théorique.
	return nowMs - journey.originDepartureMs >= UNHONORED_DEPARTED_SINCE_MS;
};

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "astuce",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/astuce-global.zip",
		realtimeResourceHrefs: ["https://gtfs.bus-tracker.fr/gtfs-rt/tcar/?tae=1&tni=1"],
		mode: "NO-TU",
		passedCallDetection: "VEHICLE",
		gtfsOptions: {
			postLoad: (resource) => {
				const metroRoute = resource.routes.get("TCAR:90");
				if (metroRoute !== undefined) {
					metroRoute.type = "SUBWAY";
				}

				const calypsoRoute = resource.routes.get("TCAR:99");
				for (const calypsoTrip of resource.trips.values()) {
					if (calypsoTrip.route !== calypsoRoute) {
						continue;
					}

					calypsoTrip.block = "TCAR:99-01";
				}

				for (const stop of resource.stops.values()) {
					if (["Boulingrin", "Gare Routière"].includes(stop.name)) {
						continue;
					}

					stop.platformCode = undefined;
				}
			},
		},
		getAheadTime: (journey) => {
			if (journey?.trip.route.id === "TCAR:99") return 5 * 60;
			return 60;
		},
		getNetworkRef: () => "ASTUCE",
		getOperatorRef: (journey, vehicle) => {
			const agencyId = journey?.trip.route.agency.id ?? vehicle?.id.split(":")[0];
			if (agencyId === "TAE" || agencyId === "TNI") return agencyId;

			if (journey !== undefined && tniOperatedLineIds.includes(stripAgencyPrefix(journey.trip.route.id))) {
				return "TNI";
			}

			if (vehicle !== undefined && isTniVehicle(+stripAgencyPrefix(vehicle.id))) {
				return "TNI";
			}

			return "TCAR";
		},
		getVehicleRef: (vehicle) => (vehicle !== undefined ? stripAgencyPrefix(vehicle.id) : undefined),
		getVoitureNumber: (journey) => {
			if (journey?.trip.block === undefined) {
				return;
			}

			const [operator, number] = journey.trip.block.split(":");

			// Lignes Transdev Rouen hors Calypso
			if (operator === "TCAR" && journey.trip.route.id !== "99") {
				return `${number.slice(0, 2)}-${number.slice(2)}`;
			}

			// Lignes TAE
			if (operator === "TAE") {
				const lineCode = TAE_VOITURE_PREFIX_2_LINE.get(number.at(0));
				if (lineCode === undefined) {
					return number;
				}

				return `${lineCode}-${number.slice(1).padStart(2, "0")}`;
			}

			// Lignes TNI (sous-traitance comprise)
			if (operator === "TNI" && number.includes("-")) {
				const [lineCode, voitureCode] = number.split("-");
				return `${lineCode}-${voitureCode.padStart(2, "0")}`;
			}
		},
		getDestination: (journey, vehicle) => {
			if (vehicle?.label) {
				return vehicle.label;
			}

			const lastServedCall = journey?.calls.findLast((call) => call.status !== "SKIPPED");
			if (lastServedCall) {
				return lastServedCall.stop.platformCode && lastServedCall.stop.name === "Boulingrin"
					? `${lastServedCall.stop.name} ${lastServedCall.stop.platformCode}`
					: lastServedCall.stop.name;
			}
		},
		mapLineRef: stripAgencyPrefix,
		isPotentiallyCanceled,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "rouen",
	computeDelayMs: 5_000,
	sources,
};

export default configuration;
