package io.github.dk900912.oplog.diff;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Default human-readable text formatter for {@link FieldDiff} entries with Chinese and English
 * locale templates.
 * <p>
 * The no-arg constructor defaults to Chinese output ({@code ；}, {@code 空}, {@code 新增「...」},
 * {@code 移除「...」}, {@code 由「...」修改为「...」}). Any {@link Locale} whose language equals
 * {@link Locale#ENGLISH} uses English templates ({@code ", "}, {@code "empty"},
 * {@code "{label} added \"{after}\""}, {@code "{label} removed \"{before}\""},
 * {@code "{label} changed from \"{before}\" to \"{after}\""}).
 *
 * @author dukui
 */
public class DefaultTextDiffFormatter implements DiffFormatter {

    private static final String CHINESE_DELIMITER = "；";
    private static final String ENGLISH_DELIMITER = ", ";
    private static final String CHINESE_EMPTY = "空";
    private static final String ENGLISH_EMPTY = "empty";

    private final boolean english;
    private final String delimiter;

    /**
     * Creates a formatter using the default Chinese templates and delimiter ({@code ；}).
     */
    public DefaultTextDiffFormatter() {
        this(Locale.SIMPLIFIED_CHINESE);
    }

    /**
     * Creates a formatter using templates selected for the given {@code locale} and its default delimiter.
     *
     * @param locale the target locale; English language selects English templates, all others select Chinese
     */
    public DefaultTextDiffFormatter(@Nullable Locale locale) {
        this(locale, defaultDelimiter(locale));
    }

    /**
     * Creates a formatter using templates selected for the given {@code locale} and an explicit delimiter.
     *
     * @param locale    the target locale; English language selects English templates, all others select Chinese
     * @param delimiter the entry delimiter; falls back to the locale default if {@code null}
     */
    public DefaultTextDiffFormatter(@Nullable Locale locale, @Nullable String delimiter) {
        this.english = isEnglish(locale);
        this.delimiter = delimiter == null ? (this.english ? ENGLISH_DELIMITER : CHINESE_DELIMITER) : delimiter;
    }

    /**
     * Creates a formatter configured with English templates and delimiter ({@code ", "}).
     *
     * @return a new English {@link DefaultTextDiffFormatter}
     */
    public static DefaultTextDiffFormatter english() {
        return new DefaultTextDiffFormatter(Locale.ENGLISH);
    }

    @Override
    public String format(List<FieldDiff> diffs) {
        if (diffs == null || diffs.isEmpty()) {
            return "";
        }
        return diffs.stream()
                .map(this::formatItem)
                .collect(Collectors.joining(delimiter));
    }

    protected String formatItem(FieldDiff diff) {
        String label = diff.effectiveLabel();
        if (english) {
            return switch (diff.changeType()) {
                case ADDED -> label + " added \"" + nullSafe(diff.effectiveAfterText()) + "\"";
                case REMOVED -> label + " removed \"" + nullSafe(diff.effectiveBeforeText()) + "\"";
                case CHANGED -> label + " changed from \"" + nullSafe(diff.effectiveBeforeText())
                        + "\" to \"" + nullSafe(diff.effectiveAfterText()) + "\"";
            };
        }
        return switch (diff.changeType()) {
            case ADDED -> label + "新增「" + nullSafe(diff.effectiveAfterText()) + "」";
            case REMOVED -> label + "移除「" + nullSafe(diff.effectiveBeforeText()) + "」";
            case CHANGED -> label + "由「" + nullSafe(diff.effectiveBeforeText()) + "」修改为「"
                    + nullSafe(diff.effectiveAfterText()) + "」";
        };
    }

    private String nullSafe(@Nullable String value) {
        if (value != null) {
            return value;
        }
        return english ? ENGLISH_EMPTY : CHINESE_EMPTY;
    }

    private static boolean isEnglish(@Nullable Locale locale) {
        return locale != null && Locale.ENGLISH.getLanguage().equals(locale.getLanguage());
    }

    private static String defaultDelimiter(@Nullable Locale locale) {
        return isEnglish(locale) ? ENGLISH_DELIMITER : CHINESE_DELIMITER;
    }
}
