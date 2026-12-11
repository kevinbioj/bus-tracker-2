import { describe, expect, it } from "vitest";

import { parsePopUp } from "./popup.js";

const header = (status: string) =>
	`<p style="line-height: 1.3em; margin: 1px; font-weight: bold;"><a href='vehicleInfo.aspx?vehicleId=27' target='_blank' class='map'>Véhicule 27</a><br>[<span style="color: #FF8A52;">${status}</span>]</p><p style="line-height: 1.3em; margin: 1px;">`;

const service = (line: string) =>
	`<br>Agent: X<br>Ligne: <span style="font-weight: bold; color: #2FA9E1;">${line}</span><br>Service véhicule: ${line} - 4<br>Service agent: <a target='_blank' rel='noopener noreferrer' style='text-decoration: none; color: inherit;' href='timetable.aspx?timetableType=Duties&ddu_name=2105'>2105</a>`;

describe("parsePopUp", () => {
	it("lit la ligne, la destination et la dernière position d'un véhicule en service", () => {
		const text = `${header("En route")}${service("T1")}<br>Destination: Hôpital via Verdun (101)<br>Prochain arrêt: Verdun<br>Dernière position: 11/12/2026 18:05:35</p>`;

		expect(parsePopUp(text)).toEqual({
			kind: "in-service",
			line: "T1",
			destination: "Hôpital via Verdun (101)",
			lastPositionAt: "11/12/2026 18:05:35",
		});
	});

	it("garde un véhicule en service dont Hawk ne donne pas la destination", () => {
		const text = `${header("En route, pas sur le trajet")}${service("T5")}<br>Prochain arrêt: Verdun<br>Dernière position: 11/12/2026 20:14:34</p>`;

		expect(parsePopUp(text)).toEqual({
			kind: "in-service",
			line: "T5",
			destination: undefined,
			lastPositionAt: "11/12/2026 20:14:34",
		});
	});

	it("écarte sans erreur un véhicule sans ligne", () => {
		const text = `${header("Défaut radio")}<br>Dernière position: 11/12/2026 14:46:13</p>`;

		expect(parsePopUp(text)).toEqual({ kind: "out-of-service", status: "Défaut radio" });
	});

	it("écarte un véhicule haut-le-pied, même rattaché à une ligne", () => {
		const text = `${header("En haut le pied")}${service("TL")}<br>Prochain arrêt: Dépôt<br>Dernière position: 11/12/2026 19:02:11</p>`;

		expect(parsePopUp(text)).toEqual({ kind: "out-of-service", status: "En haut le pied" });
	});

	it("reconnaît un véhicule éteint", () => {
		expect(parsePopUp(`${header("Eteint")}<br>Dernière position: 11/12/2026 08:00:31</p>`)).toEqual({ kind: "off" });
	});

	it("signale un véhicule en service dont la dernière position est illisible", () => {
		expect(parsePopUp(`${header("En route")}${service("T1")}</p>`)).toEqual({ kind: "unreadable", status: "En route" });
	});

	it("lit le format à étiquettes des autres réseaux Hawk", () => {
		const text = "{Route}: <b>12</b><br>{RunDestination}: Gare<br>{LastLoc}: 11/12/2026 10:00:00";

		expect(parsePopUp(text)).toEqual({
			kind: "in-service",
			line: "12",
			destination: "Gare",
			lastPositionAt: "11/12/2026 10:00:00",
		});
	});
});
