package io.github.dk900912.oplog.support.diff;

import org.jspecify.annotations.Nullable;

/**
 * Strongly-typed immutable representation of a single property, map entry, or collection element change.
 *
 * @author dukui
 */
public record FieldDiff(
        String path,
        String fieldName,
        String displayName,
        ChangeType changeType,
        @Nullable Object before,
        @Nullable Object after,
        @Nullable String beforeText,
        @Nullable String afterText
) {
    public String effectiveLabel() {
        return (displayName == null || displayName.isEmpty()) ? fieldName : displayName;
    }

    public String effectiveBeforeText() {
        return beforeText != null ? beforeText : (before == null ? null : String.valueOf(before));
    }

    public String effectiveAfterText() {
        return afterText != null ? afterText : (after == null ? null : String.valueOf(after));
    }
}
