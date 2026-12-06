import {
	localIdOf,
	normalizeLineRef,
	normalizeVehicleRef,
	toLineRef,
	toVehicleRef,
	vehicleNumberOf,
} from "@bus-tracker/contracts";
import { describe, expect, it } from "vitest";

describe("références", () => {
	it("remplace les : des valeurs", () => {
		expect(toLineRef("ASTUCE", "TNI:30")).toBe("ASTUCE:Line:TNIx30");
		expect(toVehicleRef("TAG", "SEM:C38", "12:A")).toBe("TAG:SEMxC38:Vehicle:12xA");
		expect(toVehicleRef("IDFM:1088", undefined, "TUVIM1")).toBe("IDFMx1088::Vehicle:TUVIM1");
		expect(localIdOf("ASTUCE:Line:TNIx30", "Line")).toBe("TNIx30");
		expect(vehicleNumberOf("TAG:SEMxC38:Vehicle:1234")).toBe("1234");
	});

	it("normalise une référence de ligne publiée à l'ancienne, et laisse une référence normalisée intacte", () => {
		expect(normalizeLineRef("ASTUCE:Line:TNI:30")).toBe("ASTUCE:Line:TNIx30");
		expect(normalizeLineRef("ASTUCE:Line:TNIx30")).toBe("ASTUCE:Line:TNIx30");
		expect(normalizeLineRef("ASTUCE:Line:15")).toBe("ASTUCE:Line:15");
		expect(normalizeLineRef("IDFM:1088:Line:C01742")).toBe("IDFMx1088:Line:C01742");
	});

	it("normalise une référence de véhicule publiée à l'ancienne, et laisse une référence normalisée intacte", () => {
		expect(normalizeVehicleRef("TAG:SEM:C38:Vehicle:1234", "TAG")).toBe("TAG:SEMxC38:Vehicle:1234");
		expect(normalizeVehicleRef("TAG:SEMxC38:Vehicle:1234", "TAG")).toBe("TAG:SEMxC38:Vehicle:1234");
		expect(normalizeVehicleRef("TCL::Vehicle:1:2", "TCL")).toBe("TCL::Vehicle:1x2");
		expect(normalizeVehicleRef("TCL::Vehicle:1234", "TCL")).toBe("TCL::Vehicle:1234");
		expect(normalizeVehicleRef("TCL:Vehicle:1234", "TCL")).toBe("TCL:Vehicle:1234");
		expect(normalizeVehicleRef("IDFM:1088::Vehicle:TUVIM1", "IDFM:1088")).toBe("IDFMx1088::Vehicle:TUVIM1");
		expect(normalizeVehicleRef("IDFMx1088::Vehicle:TUVIM1", "IDFM:1088")).toBe("IDFMx1088::Vehicle:TUVIM1");
		expect(normalizeVehicleRef("IDFM:1088:SNCF:RER:Vehicle:1", "IDFM:1088")).toBe("IDFMx1088:SNCFxRER:Vehicle:1");
	});
});
