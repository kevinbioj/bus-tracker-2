import type { StopDeparture, VehicleJourneyLineType } from "@bus-tracker/contracts";

export type ResolvedDeparture = Omit<StopDeparture, "lineRef"> & {
	/** Absente d'un passage qui ne vient que du suivi : la ligne y est déjà résolue. */
	lineRef?: string;
	/**
	 * Seule l'identité de la ligne voyage avec le passage : son numéro, ses couleurs et son
	 * pictogramme sont connus du client par `/networks/:id`, qu'il garde en cache.
	 */
	lineId?: number;
	/**
	 * Réseau de la ligne : il n'est pas forcément parmi ceux de la station, et le client doit savoir
	 * quel réseau demander pour la retrouver.
	 */
	lineNetworkId?: number;
	/** Vrai lorsque la course est effectivement suivie par l'application à cet instant. */
	tracked: boolean;
	/** Vrai lorsque le véhicule stationne en ce moment à l'arrêt. */
	atStop: boolean;
	/** Identifiant du véhicule qui assure la course suivie, pour en trouver le type. */
	vehicleId?: number;
	/** Numéro du véhicule qui assure la course suivie. */
	vehicleNumber?: string;
	vehicleType?: VehicleJourneyLineType;
};

/**
 * Clé de rapprochement entre un passage théorique et la course qui l'assure. L'identifiant de
 * publication ne suffit pas : une course suivie en GPS est publiée sous une clé de véhicule, que le
 * processeur ne peut pas deviner. Sa course théorique, elle, est la même de part et d'autre.
 */
export function journeyKeyOf(departure: { journeyRef?: string; serviceDate?: string }) {
	if (departure.journeyRef === undefined) return;
	return `${departure.journeyRef}|${departure.serviceDate ?? ""}`;
}

/**
 * Les références internes n'ont servi qu'au rapprochement. Celles de la course ne sont servies que si
 * personne ne la suit : c'est alors par elles, et non par `journeyId`, que le client demande sa desserte.
 */
export const toPublicDeparture = ({
	lineRef,
	journeyRef,
	serviceDate,
	vehicleId,
	...departure
}: ResolvedDeparture): Omit<ResolvedDeparture, "lineRef" | "vehicleId"> =>
	departure.tracked ? departure : { ...departure, journeyRef, serviceDate };
