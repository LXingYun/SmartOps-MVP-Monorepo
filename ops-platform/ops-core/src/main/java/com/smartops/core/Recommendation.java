package com.smartops.core;

public record Recommendation(
        String id,
        String projectId,
        String sceneCode,
        String title,
        String summary,
        String expectedBenefit,
        boolean manualConfirmationRequired
) {
}
