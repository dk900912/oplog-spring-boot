package io.github.dk900912.oplog.diff;

import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Unified immutable specification describing how before/after snapshots are acquired for diffing.
 *
 * @author dukui
 */
public final class DiffSpec {

    private static final DiffSpec EMPTY = new DiffSpec(null, null, null, null, Collections.emptySet());

    @Nullable
    private final String beforeExpr;

    @Nullable
    private final String afterExpr;

    @Nullable
    private final Supplier<Object> beforeSupplier;

    @Nullable
    private final Function<Object, Object> afterFunction;

    private final Set<String> ignoreFields;

    public DiffSpec(@Nullable String beforeExpr,
                    @Nullable String afterExpr,
                    @Nullable Supplier<Object> beforeSupplier,
                    @Nullable Function<Object, Object> afterFunction,
                    @Nullable Set<String> ignoreFields) {
        this.beforeExpr = beforeExpr;
        this.afterExpr = afterExpr;
        this.beforeSupplier = beforeSupplier;
        this.afterFunction = afterFunction;
        this.ignoreFields = sanitizeIgnoreFields(ignoreFields);
    }

    private static Set<String> sanitizeIgnoreFields(@Nullable Set<String> fields) {
        if (fields == null || fields.isEmpty()) {
            return Collections.emptySet();
        }
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        for (String field : fields) {
            if (field != null && !field.isEmpty()) {
                clean.add(field);
            }
        }
        return clean.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(clean);
    }

    public static DiffSpec empty() {
        return EMPTY;
    }

    public static DiffSpec declarative(@Nullable String beforeExpr,
                                       @Nullable String afterExpr,
                                       @Nullable Set<String> ignoreFields) {
        return new DiffSpec(beforeExpr, afterExpr, null, null, ignoreFields);
    }

    public static DiffSpec programmatic(@Nullable Supplier<Object> beforeSupplier,
                                        @Nullable Function<Object, Object> afterFunction,
                                        @Nullable Set<String> ignoreFields) {
        return new DiffSpec(null, null, beforeSupplier, afterFunction, ignoreFields);
    }

    @Nullable
    public String getBeforeExpr() {
        return beforeExpr;
    }

    @Nullable
    public String getAfterExpr() {
        return afterExpr;
    }

    @Nullable
    public Supplier<Object> getBeforeSupplier() {
        return beforeSupplier;
    }

    @Nullable
    public Function<Object, Object> getAfterFunction() {
        return afterFunction;
    }

    public Set<String> getIgnoreFields() {
        return ignoreFields;
    }

    @Override
    public String toString() {
        return "DiffSpec{beforeExpr='" + beforeExpr
                + "', afterExpr='" + afterExpr
                + "', hasBeforeSupplier=" + (beforeSupplier != null)
                + ", hasAfterFunction=" + (afterFunction != null)
                + ", ignoreFields=" + ignoreFields + '}';
    }
}
