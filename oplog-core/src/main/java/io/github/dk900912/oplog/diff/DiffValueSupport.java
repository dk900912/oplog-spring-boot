package io.github.dk900912.oplog.diff;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Currency;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Internal helper utilities for leaf value classification, semantic equality, masking,
 * date formatting, and size truncation.
 *
 * @author dukui
 */
final class DiffValueSupport {

    private static final Logger logger = LoggerFactory.getLogger(DiffValueSupport.class);

    private static final MaskerRegistry DEFAULT_REGISTRY = new MaskerRegistry();

    private DiffValueSupport() {}

    static boolean isValueType(@Nullable Object value) {
        if (value == null) {
            return true;
        }
        return isValueClass(value.getClass());
    }

    static boolean isValueClass(Class<?> type) {
        if (type.isPrimitive() || type.isEnum()) {
            return true;
        }
        return Number.class.isAssignableFrom(type)
                || Boolean.class == type
                || Character.class == type
                || CharSequence.class.isAssignableFrom(type)
                || UUID.class == type
                || URI.class == type
                || URL.class == type
                || Date.class.isAssignableFrom(type)
                || Calendar.class.isAssignableFrom(type)
                || TemporalAccessor.class.isAssignableFrom(type)
                || ZoneId.class.isAssignableFrom(type)
                || Locale.class == type
                || Currency.class == type
                || Path.class.isAssignableFrom(type)
                || Class.class == type;
    }

    static boolean isEffectivelyEmpty(@Nullable Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof CharSequence cs) {
            return cs.isEmpty();
        }
        if (value instanceof Collection<?> col) {
            return col.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return map.isEmpty();
        }
        if (value.getClass().isArray()) {
            return Array.getLength(value) == 0;
        }
        return false;
    }

    static boolean valuesEqual(@Nullable Object a, @Nullable Object b, boolean treatNullAsEmpty) {
        if (a == b) {
            return true;
        }
        if (treatNullAsEmpty && isEffectivelyEmpty(a) && isEffectivelyEmpty(b)) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        if (a instanceof BigDecimal bdA && b instanceof BigDecimal bdB) {
            return bdA.compareTo(bdB) == 0;
        }
        return Objects.equals(a, b);
    }

    static Object normalizeKey(@Nullable Object key) {
        if (key instanceof BigDecimal bd) {
            return bd.stripTrailingZeros();
        }
        return key;
    }

    static String formatKey(@Nullable Object key) {
        if (key instanceof BigDecimal bd) {
            return bd.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(key);
    }

    static List<Object> toList(Object collectionOrArray) {
        if (collectionOrArray instanceof Collection<?> col) {
            return new ArrayList<>(col);
        }
        int length = Array.getLength(collectionOrArray);
        List<Object> list = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            list.add(Array.get(collectionOrArray, i));
        }
        return list;
    }

    /**
     * Resolves the effective {@link ValueMasker} for a field. A non-blank {@code maskName} takes
     * precedence over {@code mask}; if {@code maskName} is not registered, logs a warning and
     * falls back to {@code mask} (or {@link MaskType#NONE} if {@code mask} is {@code null}).
     */
    static ValueMasker resolveMasker(@Nullable MaskType mask,
                                     @Nullable String maskName,
                                     @Nullable MaskerRegistry registry) {
        MaskType fallback = mask == null ? MaskType.NONE : mask;
        if (maskName != null && !maskName.isBlank()) {
            MaskerRegistry effectiveRegistry = registry == null ? DEFAULT_REGISTRY : registry;
            ValueMasker resolved = effectiveRegistry.resolve(maskName);
            if (resolved != null) {
                return resolved;
            }
            logger.warn("Unknown masker name '{}' configured on @DiffField; falling back to {}", maskName, fallback);
        }
        return fallback;
    }

    @Nullable
    static Object sanitize(@Nullable Object value, @Nullable ValueMasker masker, DiffOptions options) {
        if (value == null) {
            return null;
        }
        if (value instanceof Collection<?> col) {
            return sanitizeCollection(col, masker, options);
        }
        if (value.getClass().isArray()) {
            return sanitizeCollection(toList(value), masker, options);
        }
        return sanitizeScalar(value, masker, options);
    }

    private static List<Object> sanitizeCollection(Collection<?> col, @Nullable ValueMasker masker, DiffOptions options) {
        int max = options.maxCollectionSize();
        List<Object> result = new ArrayList<>(Math.min(col.size(), max + 1));
        int i = 0;
        for (Object elem : col) {
            if (i++ >= max) {
                result.add("...(" + (col.size() - max) + " more)");
                break;
            }
            result.add(sanitizeScalar(elem, masker, options));
        }
        return result;
    }

    @Nullable
    private static Object sanitizeScalar(@Nullable Object value, @Nullable ValueMasker masker, DiffOptions options) {
        if (value == null) {
            return null;
        }
        Object masked;
        if (masker == null) {
            masked = value;
        } else {
            try {
                masked = masker.mask(value);
            } catch (RuntimeException ex) {
                logger.warn("Custom ValueMasker '{}' failed while masking value of type {}: {}; falling back to '***'",
                        masker.getClass().getName(), value.getClass().getName(), ex.getMessage());
                masked = "***";
            }
        }
        if (masked instanceof String s && s.length() > options.maxStringLength()) {
            return s.substring(0, options.maxStringLength()) + "...";
        }
        return masked;
    }

    @Nullable
    static String formatDateIfNeeded(@Nullable Object value, String pattern) {
        if (value == null || pattern == null || pattern.isEmpty()) {
            return null;
        }
        try {
            if (value instanceof TemporalAccessor temporal) {
                return DateTimeFormatter.ofPattern(pattern).format(temporal);
            }
            if (value instanceof Date date) {
                return new SimpleDateFormat(pattern).format(date);
            }
            if (value instanceof Calendar calendar) {
                return new SimpleDateFormat(pattern).format(calendar.getTime());
            }
        } catch (DateTimeException | IllegalArgumentException ex) {
            logger.warn("Failed to format value of type {} with date pattern '{}': {}",
                    value.getClass().getName(), pattern, ex.getMessage());
        }
        return null;
    }

    static FieldDiff buildFieldDiff(String path,
                                    String fieldName,
                                    String displayName,
                                    ChangeType changeType,
                                    @Nullable Object before,
                                    @Nullable Object after,
                                    @Nullable ValueMasker masker,
                                    String dateFormat,
                                    DiffOptions options) {
        Object sanitizedBefore = sanitize(before, masker, options);
        Object sanitizedAfter = sanitize(after, masker, options);
        boolean isMasked = masker != null && masker != MaskType.NONE;
        String beforeText = isMasked
                ? (sanitizedBefore == null ? null : String.valueOf(sanitizedBefore))
                : formatDateIfNeeded(before, dateFormat);
        String afterText = isMasked
                ? (sanitizedAfter == null ? null : String.valueOf(sanitizedAfter))
                : formatDateIfNeeded(after, dateFormat);
        return new FieldDiff(path, fieldName, displayName, changeType, sanitizedBefore, sanitizedAfter, beforeText, afterText);
    }

    static boolean isJdkPackage(Class<?> type) {
        String name = type.getName();
        return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("sun.") || name.startsWith("jdk.");
    }
}
