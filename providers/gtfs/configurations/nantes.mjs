import { lastServedStopName } from "./shared/journey.mjs";
import { LICENCE_OUVERTE_2 } from "./shared/licenses.mjs";
import { zenbus } from "./shared/zenbus.mjs";

const nantesExcludedLines = [
	"27",
	"28",
	"33",
	"40",
	"42",
	"47",
	"59",
	"60",
	"66",
	"67",
	"71",
	"75",
	"77",
	"78",
	"79",
	"80",
	"81",
	"87",
	"88",
	"89",
	"95",
	"96",
	"101",
	"102",
	"105",
	"107",
	"108",
	"109",
	"117",
	"118",
	"119",
	"128",
	"129",
	"131",
	"135",
	"138",
	"141",
	"149",
	"157",
	"158",
	"179",
	"E1",
	"E4",
	"E5",
	"E8",
	"N1",
	"N2",
	"LCE",
	"LCN",
	"LCO",
	"93",
	"91",
];

const nantesZenbusVehicleIdToLabel = new Map([
	["4885658863665152", "1006"],
	["4865174679846912", "1007"],
	["4820935575076864", "1008"],
	["6490944494895104", "1045"],
	["911500002", "1049"],
	["5138349385842688", "1050"],
	// ["4918306319368192", "1052"], // old Zenbus tablet id
	["4890796839927808", "1052"],
	// ["4883724853313536", "1053"], // old Zenbus tablet id
	["4915944330625024", "1053"],
	["5200553242001408", "1054"],
	["5138498984083456", "1055"],
	["5072728132419584", "1056"],
	["5132913748213760", "1057"],
	["4867052192923648", "1058"],
	// ["4801682455134208", "1059"], // old Zenbus tablet id
	["4863123157680128", "1059"],
	["5132112334159872", "1060"],
	["895000002", "1061"],
	["5122400943341568", "1062"],
	["904980019", "1063"],
	["892980002", "1064"],
	// ["4848532587544576", "1071"], // old Zenbus tablet id
	["5483199147802624", "1071"],
	["880900025", "1073"],
	["897200002", "1074"],
	["905030002", "1080"],
	["884990002", "1081"],
	["883370002", "1082"],
	// ["4905426115100672", "1083"], // old Vehicle + Zenbus tablet id
	["4925107238600704", "1083"],
	["885170002", "1084"],
	["909310002", "1085"],
	["5182534931447808", "1086"],
	["892890033", "1087"],
	["901640003", "1088"],
	// ["5095547666956288", "1089"], // old Zenbus tablet id
	["5943247456174080", "1089"],
	["900880003", "1090"],
	["882910002", "1091"],
	["5130500127588352", "1092"],
	["4826052418338816", "1093"],
	["5088398328987648", "1094"],
	["4848286935547904", "1095"],
	["6032212800569344", "1096"],
	["5993359318450176", "1097"],
	["5095547666956288", "1098"], // took 1089's tablet on Oct 12
	["886860002", "1100"],
	// ["900890002", "1101"], // old Zenbus tablet id
	["4921209924878336", "1101"],
	["900940030", "1102"],
	// ["880900026", "1103"],
	["4911918094483456", "1103"], // since 2026-09-17
	// ["4895557152669696", "1104"],
	["4807134115004416", "1104"],
	["912870002", "1105"],
	["5173084644442112", "1106"],
	["6015853221904384", "1107"],
	["5193131202969600", "1108"],
	["892890034", "1109"],
	// ["4902176938786816", "1110"],
	["4808773718769664", "1110"], // since 2025-09-27
	["5201965212499968", "1111"],
	["6267566504804352", "1112"],
	["4912837504794624", "1113"],
	["912900002", "1130"],
	["5171109932564480", "1131"],
]);

/** @type {import('../src/model/source.ts').SourceOptions[]} */
const sources = [
	{
		id: "nantes",
		license: LICENCE_OUVERTE_2,
		staticResourceHref: "https://gtfs.bus-tracker.fr/naolib.zip",
		realtimeResourceHrefs: [
			{
				href: `https://api.okina.fr/gateway/semgtfsrt/realtime/trip-updates/NAOLIBORG?api-key=${process.env.GRAVITEE_NAOLIBORG_API_KEY}`,
				pollMs: 60_000,
			},
			// "https://api.staging.okina.fr/gateway/semgtfsrt/realtime/vehicle-positions/NAOLIBORG",
			{ href: "https://proxy.transport.data.gouv.fr/resource/naolib-nantes-gtfs-rt-alerts", pollMs: 120_000 },
		],
		excludeScheduled: (trip) => nantesExcludedLines.includes(trip.route.name),
		getNetworkRef: () => "NAOLIB",
		getVehicleRef: () => undefined,
		getDestination: lastServedStopName,
		isValidJourney: (journey) => !nantesExcludedLines.includes(journey.line?.number),
		mapLineRef: (lineRef) => lineRef.slice(lineRef.lastIndexOf(":") + 1),
		mapStopRef: (stopRef) => stopRef.slice(stopRef.lastIndexOf(":") + 1),
		mapTripRef: (tripRef) => tripRef.slice(tripRef.lastIndexOf(":") + 1),
		mapTripUpdate: (tripUpdate) => {
			tripUpdate.trip.tripId = `FR_NAOLIB:VehicleJourney:${tripUpdate.trip.tripId.split(":").slice(2).join(":").trim()}`;
			tripUpdate.vehicle = undefined;
			return tripUpdate;
		},
	},
	{
		id: "nantes-zenbus",
		...zenbus("tan", { vehicles: nantesZenbusVehicleIdToLabel }),
		excludeScheduled: false,
		getNetworkRef: () => "NAOLIB",
		getDestination: lastServedStopName,
	},
];

/** @type {import('../src/configuration/configuration.ts').Configuration} */
const configuration = {
	id: "nantes",
	computeDelayMs: 15_000,
	sources,
};

export default configuration;
