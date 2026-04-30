package com.smartops.core;

public record ControlResult(
        String commandId,
        boolean approved,
        boolean executed,
        String message
) {
}
