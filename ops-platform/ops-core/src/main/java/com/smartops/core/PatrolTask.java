package com.smartops.core;

public record PatrolTask(
        String id,
        String projectId,
        String title,
        String routeName,
        String assignee,
        PatrolTaskStatus status,
        long plannedAt
) {
}
