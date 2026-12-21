package io.github.dk900912.oplog.support.diff;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Default human-readable text formatter for {@link FieldDiff} entries.
 *
 * @author dukui
 */
public class DefaultTextDiffFormatter implements DiffFormatter {

    @Override
    public String format(List<FieldDiff> diffs) {
        if (diffs == null || diffs.isEmpty()) {
            return "";
        }
        return diffs.stream()
                .map(this::formatItem)
                .collect(Collectors.joining("；"));
    }

    protected String formatItem(FieldDiff diff) {
        String label = diff.effectiveLabel();
        return switch (diff.changeType()) {
            case ADDED -> label + "新增「" + nullSafe(diff.effectiveAfterText()) + "」";
            case REMOVED -> label + "移除「" + nullSafe(diff.effectiveBeforeText()) + "」";
            case CHANGED -> label + "由「" + nullSafe(diff.effectiveBeforeText()) + "」修改为「"
                    + nullSafe(diff.effectiveAfterText()) + "」";
        };
    }

    private String nullSafe(String value) {
        return value == null ? "空" : value;
    }
}
