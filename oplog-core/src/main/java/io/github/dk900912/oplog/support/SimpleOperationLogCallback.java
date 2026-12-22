package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.diff.DiffSpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Programmatic callback for executing business logic with operation-log semantics.
 *
 * @author dukui
 */
public abstract class SimpleOperationLogCallback<T, E extends Throwable> implements OperationLogCallback<T, E> {

    private static final Logger logger = LoggerFactory.getLogger(SimpleOperationLogCallback.class);

    protected final BizCategory bizCategory;

    @Nullable
    protected final String bizCategoryCode;

    protected final String bizTarget;

    protected final Object bizNo;

    private final DiffSpec diffSpec;

    protected SimpleOperationLogCallback(BizCategory bizCategory, String bizTarget, Object bizNo) {
        this(bizCategory, bizTarget, bizNo, DiffSpec.empty());
    }

    protected SimpleOperationLogCallback(BizCategory bizCategory,
                                         String bizTarget,
                                         Object bizNo,
                                         @Nullable Supplier<Object> beforeSupplier,
                                         @Nullable Function<T, Object> afterFunction) {
        this(bizCategory, bizTarget, bizNo, beforeSupplier, afterFunction, Collections.emptySet());
    }

    @SuppressWarnings("unchecked")
    protected SimpleOperationLogCallback(BizCategory bizCategory,
                                         String bizTarget,
                                         Object bizNo,
                                         @Nullable Supplier<Object> beforeSupplier,
                                         @Nullable Function<T, Object> afterFunction,
                                         @Nullable Set<String> ignoreFields) {
        this(bizCategory, bizTarget, bizNo,
                DiffSpec.programmatic(beforeSupplier, (Function<Object, Object>) afterFunction, ignoreFields));
    }

    protected SimpleOperationLogCallback(BizCategory bizCategory,
                                         String bizTarget,
                                         Object bizNo,
                                         @Nullable DiffSpec diffSpec) {
        this(bizCategory, bizTarget, bizNo, diffSpec, null);
    }

    @SuppressWarnings("unchecked")
    protected SimpleOperationLogCallback(BizCategory bizCategory,
                                         @Nullable String bizCategoryCode,
                                         String bizTarget,
                                         Object bizNo,
                                         @Nullable Supplier<Object> beforeSupplier,
                                         @Nullable Function<T, Object> afterFunction,
                                         @Nullable Set<String> ignoreFields) {
        this(bizCategory, bizTarget, bizNo,
                DiffSpec.programmatic(beforeSupplier, (Function<Object, Object>) afterFunction, ignoreFields),
                bizCategoryCode);
    }

    private SimpleOperationLogCallback(BizCategory bizCategory,
                                       String bizTarget,
                                       Object bizNo,
                                       @Nullable DiffSpec diffSpec,
                                       @Nullable String bizCategoryCode) {
        this.bizCategory = Objects.requireNonNull(bizCategory, "bizCategory must not be null");
        this.bizCategoryCode = bizCategoryCode;
        this.bizTarget = bizTarget;
        this.bizNo = bizNo;
        this.diffSpec = diffSpec == null ? DiffSpec.empty() : diffSpec;
    }

    public final BizCategory getBizCategory() {
        return bizCategory;
    }

    @Nullable
    public final String getBizCategoryCode() {
        return bizCategoryCode;
    }

    public final String getBizTarget() {
        return bizTarget;
    }

    public final Object getBizNo() {
        return bizNo;
    }

    public final DiffSpec getDiffSpec() {
        return diffSpec;
    }

    @Override
    public final T doWithOperationLog(OperationLogContext context) throws E {
        if (logger.isDebugEnabled()) {
            logger.debug("0={======> {} <======}=0", context);
        }
        return doBizAction();
    }

    protected abstract T doBizAction() throws E;

    public static <T, E extends Throwable> Builder<T, E> builder() {
        return new Builder<>();
    }

    @FunctionalInterface
    public interface ThrowingSupplier<T, E extends Throwable> {
        T get() throws E;
    }

    public static final class Builder<T, E extends Throwable> {
        private BizCategory bizCategory;
        @Nullable
        private String bizCategoryCode;
        private String bizTarget;
        private Object bizNo;
        private Supplier<Object> beforeSupplier;
        private Function<T, Object> afterFunction;
        private Set<String> ignoreFields = Collections.emptySet();
        private ThrowingSupplier<T, E> action;

        private Builder() {}

        public Builder<T, E> bizCategory(BizCategory bizCategory) {
            this.bizCategory = bizCategory;
            return this;
        }

        public Builder<T, E> bizCategoryCode(@Nullable String bizCategoryCode) {
            this.bizCategoryCode = bizCategoryCode;
            return this;
        }

        public Builder<T, E> bizTarget(String bizTarget) {
            this.bizTarget = bizTarget;
            return this;
        }

        public Builder<T, E> bizNo(Object bizNo) {
            this.bizNo = bizNo;
            return this;
        }

        public Builder<T, E> before(Supplier<Object> beforeSupplier) {
            this.beforeSupplier = beforeSupplier;
            return this;
        }

        public Builder<T, E> after(Function<T, Object> afterFunction) {
            this.afterFunction = afterFunction;
            return this;
        }

        public Builder<T, E> after(Supplier<Object> afterSupplier) {
            this.afterFunction = afterSupplier == null ? null : ignored -> afterSupplier.get();
            return this;
        }

        public Builder<T, E> ignoreFields(String... fields) {
            if (fields == null || fields.length == 0) {
                this.ignoreFields = Collections.emptySet();
            } else {
                java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
                for (String field : fields) {
                    if (field != null && !field.isEmpty()) {
                        set.add(field);
                    }
                }
                this.ignoreFields = Collections.unmodifiableSet(set);
            }
            return this;
        }

        public Builder<T, E> action(ThrowingSupplier<T, E> action) {
            this.action = action;
            return this;
        }

        public SimpleOperationLogCallback<T, E> build() {
            Objects.requireNonNull(action, "action must not be null");
            BizCategory effectiveCategory = this.bizCategory;
            if (effectiveCategory == null && this.bizCategoryCode != null && !this.bizCategoryCode.isBlank()) {
                effectiveCategory = BizCategory.CUSTOM;
            }
            final ThrowingSupplier<T, E> targetAction = action;
            return new SimpleOperationLogCallback<>(
                    effectiveCategory, bizCategoryCode, bizTarget, bizNo, beforeSupplier, afterFunction, ignoreFields) {
                @Override
                protected T doBizAction() throws E {
                    return targetAction.get();
                }
            };
        }
    }
}
