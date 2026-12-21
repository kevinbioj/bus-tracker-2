export const localizedName = (name: Record<string, string>, locale = "fr") =>
	name[locale] ?? name.fr ?? Object.values(name)[0] ?? "";
