package com.smartops.core;

public record WorkOrder(
        String id,
        String projectId,
        String title,
        String assignee,
        WorkOrderStatus status,
        String sourceAlarmId,
        long createdAt
) {
}
