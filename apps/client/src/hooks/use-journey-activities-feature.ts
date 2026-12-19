import { useFeatureFlag } from "~/hooks/use-feature-flag";

export function useJourneyActivitiesFeature() {
	return useFeatureFlag("journey-activities");
}
