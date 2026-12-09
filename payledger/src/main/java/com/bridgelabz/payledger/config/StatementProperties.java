package com.bridgelabz.payledger.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for account statement storage and validation limits.
 */
@ConfigurationProperties(prefix = "app.statements")
public record StatementProperties(
        String storageDir,
        Integer maxRangeDays
) {
    public String resolvedStorageDir() {
        return storageDir != null && !storageDir.isBlank() ? storageDir.trim() : "./data/statements";
    }

    public int resolvedMaxRangeDays() {
        return maxRangeDays != null && maxRangeDays > 0 ? maxRangeDays : 366;
    }
}
