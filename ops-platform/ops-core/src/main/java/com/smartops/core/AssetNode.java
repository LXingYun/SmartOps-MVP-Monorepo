package com.smartops.core;

public record AssetNode(
        String id,
        String parentId,
        String projectId,
        String name,
        AssetType type,
        String systemCode,
        boolean lowRiskWritable
) {
}
