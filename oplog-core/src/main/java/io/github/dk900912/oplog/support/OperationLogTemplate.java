package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.context.OperationLogContextStrategy;
import io.github.dk900912.oplog.context.OperationLogContextSupport;
import io.github.dk900912.oplog.context.OperationLogSynchronizationManager;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.MethodInvocationResult;
import io.github.dk900912.oplog.model.OperationLogInfo;
import io.github.dk900912.oplog.model.OperationLogMetadata;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.model.SpelEvaluationTarget;
import io.github.dk900912.oplog.parser.OperationLogSpelParser;
import io.github.dk900912.oplog.parser.OperationLogMetadataParser;
import io.github.dk900912.oplog.parser.EndpointResolver;
import io.github.dk900912.oplog.parser.RequestMappingParser;
import io.github.dk900912.oplog.service.LogRecordCustomizer;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperationResultAnalyzerService;
import io.github.dk900912.oplog.service.OperatorService;
import io.github.dk900912.oplog.diff.DefaultDiffEngine;
import io.github.dk900912.oplog.diff.DefaultTextDiffFormatter;
import io.github.dk900912.oplog.diff.DiffEngine;
import io.github.dk900912.oplog.diff.DiffFormatter;
import io.github.dk900912.oplog.diff.DiffOptions;
import io.github.dk900912.oplog.diff.DiffSpec;
import io.github.dk900912.oplog.diff.FieldDiff;
import org.aopalliance.intercept.MethodInvocation;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.BeanFactoryAware;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;
import org.springframework.util.ClassUtils;
import org.springframework.util.StopWatch;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

import static io.github.dk900912.oplog.context.OperationLogContext.CURRENT_CONTENT;
import static io.github.dk900912.oplog.context.OperationLogContext.HAS_CURRENT_CONTENT;
import static io.github.dk900912.oplog.context.OperationLogContext.OPERATION_LOG_INFO;
import static io.github.dk900912.oplog.context.OperationLogContext.PREVIOUS_CONTENT;

/**
 * Template class that simplifies the execution of business logic with operation log semantics.
 * <p>
 * This class is thread-safe and suitable for concurrent access.
 *
 * @author dukui
 */
public class OperationLogTemplate implements OperationLogOperations, BeanFactoryAware {

    private static final Logger logger = LoggerFactory.getLogger(OperationLogTemplate.class);

    private OperatorService operatorService;

    private LogRecordPersistenceService logRecordPersistenceService;

    private OperationResultAnalyzerService operationResultAnalyzerService;

    private DiffEngine diffEngine = new DefaultDiffEngine();

    private DiffFormatter diffFormatter = new DefaultTextDiffFormatter();

    private DiffOptions diffOptions = DiffOptions.defaults();

    private boolean diffOnFailure = false;

    private OperationLogSpelParser spExprParser;

    private EndpointResolver endpointResolver;

    private OperationLogMetadataParser annotationParser;

    private volatile @Nullable OperationLogContextStrategy contextStrategy;

    private final Object logRecordCustomizersMonitor = new Object();

    private volatile List<LogRecordCustomizer> logRecordCustomizers = Collections.emptyList();

    private final Object callbackHandlersMonitor = new Object();

    private final List<OperationLogCallbackHandler> customCallbackHandlers = new ArrayList<>();

    private final List<OperationLogCallbackHandler> defaultCallbackHandlers;

    private volatile List<OperationLogCallbackHandler> callbackHandlers;

    private final String tenant;

    public OperationLogTemplate(String tenant) {
        this.spExprParser = new OperationLogSpelParser();
        this.endpointResolver = new RequestMappingParser();
        this.annotationParser = new OperationLogMetadataParser();
        this.tenant = tenant;
        this.defaultCallbackHandlers = List.of(
                new MethodInvocationCallbackHandler(),
                new SimpleCallbackHandler()
        );
        this.callbackHandlers = this.defaultCallbackHandlers;
    }

    @Override
    public void setBeanFactory(BeanFactory beanFactory) throws BeansException {
        this.spExprParser.setBeanFactory(beanFactory);
    }

    public void setOperatorService(OperatorService operatorService) {
        this.operatorService = operatorService;
    }

    public void setLogRecordPersistenceService(LogRecordPersistenceService logRecordPersistenceService) {
        this.logRecordPersistenceService = logRecordPersistenceService;
    }

    public void setOperationResultAnalyzerService(OperationResultAnalyzerService operationResultAnalyzerService) {
        this.operationResultAnalyzerService = operationResultAnalyzerService;
    }

    public void setDiffEngine(DiffEngine diffEngine) {
        this.diffEngine = Objects.requireNonNull(diffEngine, "diffEngine must not be null");
    }

    public void setDiffFormatter(DiffFormatter diffFormatter) {
        this.diffFormatter = Objects.requireNonNull(diffFormatter, "diffFormatter must not be null");
    }

    public void setDiffOptions(DiffOptions diffOptions) {
        this.diffOptions = Objects.requireNonNull(diffOptions, "diffOptions must not be null");
    }

    public void setDiffOnFailure(boolean diffOnFailure) {
        this.diffOnFailure = diffOnFailure;
    }

    /**
     * Replace the registered {@link LogRecordCustomizer} chain invoked before persistence.
     * Passing {@code null} or an empty list clears all customizers.
     *
     * @param customizers the customizers to register in execution order
     */
    public void setLogRecordCustomizers(List<LogRecordCustomizer> customizers) {
        synchronized (this.logRecordCustomizersMonitor) {
            if (customizers == null || customizers.isEmpty()) {
                this.logRecordCustomizers = Collections.emptyList();
                return;
            }
            List<LogRecordCustomizer> copy = new ArrayList<>(customizers.size());
            for (LogRecordCustomizer customizer : customizers) {
                if (customizer != null) {
                    copy.add(customizer);
                }
            }
            this.logRecordCustomizers = Collections.unmodifiableList(copy);
        }
    }

    /**
     * Append a single {@link LogRecordCustomizer} to the end of the customization chain.
     *
     * @param customizer the customizer to add (must not be {@code null})
     */
    public void addLogRecordCustomizer(LogRecordCustomizer customizer) {
        Objects.requireNonNull(customizer, "customizer must not be null");
        synchronized (this.logRecordCustomizersMonitor) {
            List<LogRecordCustomizer> copy = new ArrayList<>(this.logRecordCustomizers.size() + 1);
            copy.addAll(this.logRecordCustomizers);
            copy.add(customizer);
            this.logRecordCustomizers = Collections.unmodifiableList(copy);
        }
    }

    /**
     * Replace custom {@link OperationLogCallbackHandler} instances, prepended before the
     * built-in handlers so custom handlers can extend or override default resolution.
     * Passing {@code null} or an empty list restores only the built-in handlers.
     *
     * @param handlers the custom callback handlers in evaluation order
     */
    public void setCallbackHandlers(List<OperationLogCallbackHandler> handlers) {
        synchronized (this.callbackHandlersMonitor) {
            this.customCallbackHandlers.clear();
            if (handlers != null) {
                for (OperationLogCallbackHandler handler : handlers) {
                    if (handler != null) {
                        this.customCallbackHandlers.add(handler);
                    }
                }
            }
            rebuildCallbackHandlers();
        }
    }

    /**
     * Register a custom {@link OperationLogCallbackHandler}, evaluated before the built-in
     * handlers while preserving insertion order among custom handlers.
     *
     * @param handler the callback handler to add (must not be {@code null})
     */
    public void addCallbackHandler(OperationLogCallbackHandler handler) {
        Objects.requireNonNull(handler, "handler must not be null");
        synchronized (this.callbackHandlersMonitor) {
            this.customCallbackHandlers.add(handler);
            rebuildCallbackHandlers();
        }
    }

    /**
     * Set a custom {@link OperationLogContextStrategy} used to bind and clear execution
     * contexts instead of the static {@link OperationLogSynchronizationManager}.
     *
     * @param contextStrategy the strategy to use, or {@code null} to fall back to the default manager
     */
    public void setContextStrategy(@Nullable OperationLogContextStrategy contextStrategy) {
        this.contextStrategy = contextStrategy;
    }

    /**
     * Set the {@link OperationLogSpelParser} used for metadata and snapshot expression evaluation.
     *
     * @param spelParser the SpEL parser to use (must not be {@code null})
     */
    public void setSpelParser(OperationLogSpelParser spelParser) {
        this.spExprParser = Objects.requireNonNull(spelParser, "spelParser must not be null");
    }

    /**
     * Set the {@link EndpointResolver} used to extract endpoint metadata from intercepted methods.
     *
     * @param endpointResolver the endpoint resolver to use (must not be {@code null})
     */
    public void setEndpointResolver(EndpointResolver endpointResolver) {
        this.endpointResolver = Objects.requireNonNull(endpointResolver, "endpointResolver must not be null");
    }

    /**
     * Set the {@link RequestMappingParser} used to extract HTTP mapping metadata from intercepted methods.
     * Delegates to {@link #setEndpointResolver(EndpointResolver)}.
     *
     * @param requestMappingParser the request mapping parser to use (must not be {@code null})
     * @deprecated since 3.0.0 in favor of {@link #setEndpointResolver(EndpointResolver)}
     */
    @Deprecated(since = "3.0.0")
    public void setRequestMappingParser(RequestMappingParser requestMappingParser) {
        setEndpointResolver(Objects.requireNonNull(requestMappingParser, "requestMappingParser must not be null"));
    }

    /**
     * Set the {@link OperationLogMetadataParser} used to resolve {@code @OperationLog} metadata.
     *
     * @param metadataParser the metadata parser to use (must not be {@code null})
     */
    public void setMetadataParser(OperationLogMetadataParser metadataParser) {
        this.annotationParser = Objects.requireNonNull(metadataParser, "metadataParser must not be null");
    }

    private void rebuildCallbackHandlers() {
        if (this.customCallbackHandlers.isEmpty()) {
            this.callbackHandlers = this.defaultCallbackHandlers;
            return;
        }
        List<OperationLogCallbackHandler> combined =
                new ArrayList<>(this.customCallbackHandlers.size() + this.defaultCallbackHandlers.size());
        combined.addAll(this.customCallbackHandlers);
        combined.addAll(this.defaultCallbackHandlers);
        this.callbackHandlers = Collections.unmodifiableList(combined);
    }

    @Override
    public final <T, E extends Throwable> T execute(OperationLogCallback<T, E> operationLogCallback) throws E {
        Assert.notNull(operationLogCallback, "Callback instance must not be null");
        return doExecute(operationLogCallback);
    }

    @SuppressWarnings("unchecked")
    protected <T, E extends Throwable> T doExecute(OperationLogCallback<T, E> operationLogCallback) throws E {
        OperationLogContextStrategy strategy = this.contextStrategy;
        OperationLogContext context = bind(strategy);
        E targetThrowable = null;
        T result = null;
        StopWatch stopWatch = new StopWatch();
        boolean preProcessCompleted = false;
        OperationLogCallbackHandler handler = null;
        MethodInvocation invocation = null;
        try {
            handler = resolveCallbackHandler(operationLogCallback);
            invocation = handler.resolveInvocation(operationLogCallback);
            preProcessBeforeTargetExecution(handler, operationLogCallback, context);
            preProcessCompleted = true;

            stopWatch.start();
            try {
                result = operationLogCallback.doWithOperationLog(context);
            } catch (Throwable ex) {
                targetThrowable = (E) ex;
            } finally {
                stopWatch.stop();
            }
        } finally {
            unBind(strategy);
        }

        if (preProcessCompleted) {
            postProcessSafely(handler, operationLogCallback,
                    new MethodInvocationResult(invocation, result, targetThrowable, stopWatch), context);
        }

        if (targetThrowable != null) {
            throw targetThrowable;
        }
        return result;
    }

    private OperationLogContext bind(@Nullable OperationLogContextStrategy strategy) {
        OperationLogContext parent = strategy != null
                ? strategy.getContext()
                : OperationLogSynchronizationManager.getContext();
        OperationLogContext context = new OperationLogContextSupport(parent);
        if (strategy != null) {
            strategy.setContext(context);
        } else {
            OperationLogSynchronizationManager.register(context);
        }
        return context;
    }

    private void unBind(@Nullable OperationLogContextStrategy strategy) {
        if (strategy != null) {
            strategy.clearContext();
        } else {
            OperationLogSynchronizationManager.clear();
        }
    }

    private OperationLogCallbackHandler resolveCallbackHandler(OperationLogCallback<?, ?> callback) {
        for (OperationLogCallbackHandler handler : this.callbackHandlers) {
            if (handler.supports(callback)) {
                return handler;
            }
        }
        throw new IllegalStateException("Unsupported OperationLogCallback: " + callback.getClass().getName());
    }

    private void preProcessBeforeTargetExecution(OperationLogCallbackHandler handler,
                                                 OperationLogCallback<?, ?> callback,
                                                 OperationLogContext context) {
        OperationLogInfo info = handler.resolveInfo(callback, context);
        if (info == null) {
            throw new IllegalStateException("OperationLogCallbackHandler returned null OperationLogInfo for: "
                    + callback.getClass().getName());
        }
        context.setAttribute(OPERATION_LOG_INFO, info);
        if (diffOptions.enabled() && handler.hasBefore(callback, info)) {
            Object previousContent = resolveBeforeSafely(handler, callback, info);
            context.setAttribute(PREVIOUS_CONTENT, previousContent);
        }
    }

    private void postProcessSafely(OperationLogCallbackHandler handler,
                                   OperationLogCallback<?, ?> callback,
                                   MethodInvocationResult invocationResult,
                                   OperationLogContext context) {
        try {
            LogRecord logRecord = encapsulateLogRecord(handler, callback, invocationResult, context);
            applyCustomizersSafely(logRecord, context);
            if (logRecordPersistenceService != null) {
                logRecordPersistenceService.persist(logRecord);
            }
        } catch (Throwable ex) {
            // Never let operation-log persistence failures mask the original business exception or break the call.
            logger.error("Failed to record or persist operation log: {}", ex.getMessage(), ex);
        }
    }

    private LogRecord encapsulateLogRecord(OperationLogCallbackHandler handler,
                                           OperationLogCallback<?, ?> callback,
                                           MethodInvocationResult invocationResult,
                                           OperationLogContext context) {
        Object result = invocationResult.getResult();
        Throwable throwable = invocationResult.getThrowable();
        StopWatch performance = invocationResult.getPerformance();
        MethodInvocation invocation = invocationResult.getMethodInvocation();

        OperationLogInfo info = (OperationLogInfo) context.getAttribute(OPERATION_LOG_INFO);
        boolean isSuccess = isSuccess(throwable, result);

        // Support deferred #result-based bizTarget / bizNo evaluation (e.g. CREATE returning generated ID).
        String bizTarget = info.getBizTarget();
        if (bizTarget == null && invocation != null && spExprParser.referencesResult(info.getBizTargetExpr()) && throwable == null) {
            Object resolved = spExprParser.parseExpression(invocation, result, true, info.getBizTargetExpr());
            bizTarget = resolved == null ? null : String.valueOf(resolved);
        }
        String bizNo = info.getBizNo();
        if (bizNo == null && invocation != null && spExprParser.referencesResult(info.getBizNoExpr()) && throwable == null) {
            Object resolved = spExprParser.parseExpression(invocation, result, true, info.getBizNoExpr());
            bizNo = resolved == null ? null : String.valueOf(resolved);
        }

        Object previousContent = diffOptions.enabled() ? context.getAttribute(PREVIOUS_CONTENT) : null;
        Object currentContent = diffOptions.enabled() ? context.getAttribute(CURRENT_CONTENT) : null;
        boolean explicitAfter = Boolean.TRUE.equals(context.getAttribute(HAS_CURRENT_CONTENT));

        DiffSpec diffSpec = info.getDiffSpec();
        boolean shouldEvaluateAfter = diffOptions.enabled() && !explicitAfter && (isSuccess || diffOnFailure);
        if (shouldEvaluateAfter) {
            currentContent = resolveAfterSafely(handler, callback, info, result, isSuccess);
        }

        List<FieldDiff> contentDiff = Collections.emptyList();
        String contentDiffText = "";
        boolean shouldDiff = diffOptions.enabled()
                && (isSuccess || diffOnFailure)
                && (previousContent != null || currentContent != null);
        if (shouldDiff) {
            contentDiff = computeDiffSafely(previousContent, currentContent, diffSpec);
            contentDiffText = formatDiffSafely(contentDiff);
        }

        Operator operator = getOperator();
        Class<?> targetClass = (invocation != null && invocation.getThis() != null)
                ? ClassUtils.getUserClass(invocation.getThis())
                : null;
        String requestMapping = Optional.ofNullable(invocation)
                .map(MethodInvocation::getMethod)
                .map(method -> endpointResolver.resolve(method, targetClass))
                .orElse(null);
        String operationCategoryCode = StringUtils.isNotBlank(info.getBizCategoryCode())
                ? info.getBizCategoryCode().trim()
                : (info.getBizCategory() == null ? null : info.getBizCategory().name());

        return LogRecord.builder()
                .withBizNo(bizNo)
                .withOperationCategory(info.getBizCategory())
                .withOperationCategoryCode(operationCategoryCode)
                .withOperationTarget(bizTarget)
                .withPreviousContent(previousContent)
                .withCurrentContent(currentContent)
                .withContentDiff(contentDiff)
                .withContentDiffText(contentDiffText)
                .withTenant(this.tenant)
                .withOperatorId(operator.getOperatorId())
                .withOperatorName(operator.getOperatorName())
                .withOperatorIp(operator.getIp())
                .withRequestMapping(requestMapping)
                .withOperationResult(isSuccess)
                .withErrorMessage(resolveErrorMessage(throwable))
                .withOperationTime(LocalDateTime.now())
                .withTargetExecutionTime(performance.getTotalTimeMillis())
                .build();
    }

    private void applyCustomizersSafely(LogRecord logRecord, OperationLogContext context) {
        List<LogRecordCustomizer> customizers = this.logRecordCustomizers;
        if (customizers.isEmpty()) {
            return;
        }
        for (LogRecordCustomizer customizer : customizers) {
            try {
                customizer.customize(logRecord, context);
            } catch (RuntimeException ex) {
                logger.warn("Failed to apply LogRecordCustomizer '{}': {}",
                        customizer.getClass().getName(), ex.getMessage(), ex);
            }
        }
    }

    @Nullable
    private String resolveErrorMessage(@Nullable Throwable throwable) {
        if (throwable == null) {
            return null;
        }
        String message = throwable.getMessage();
        return StringUtils.isNotBlank(message) ? message : throwable.getClass().getSimpleName();
    }

    @Nullable
    private Object resolveBeforeSafely(OperationLogCallbackHandler handler,
                                       OperationLogCallback<?, ?> callback,
                                       OperationLogInfo info) {
        try {
            return handler.resolveBefore(callback, info);
        } catch (RuntimeException ex) {
            logger.warn("Failed to resolve before snapshot for callback '{}': {}",
                    callback.getClass().getName(), ex.getMessage(), ex);
            return null;
        }
    }

    @Nullable
    private Object resolveAfterSafely(OperationLogCallbackHandler handler,
                                      OperationLogCallback<?, ?> callback,
                                      OperationLogInfo info,
                                      @Nullable Object result,
                                      boolean succeeded) {
        try {
            return handler.resolveAfter(callback, info, result, succeeded);
        } catch (RuntimeException ex) {
            logger.warn("Failed to resolve after snapshot for callback '{}': {}",
                    callback.getClass().getName(), ex.getMessage(), ex);
            return null;
        }
    }

    @Nullable
    private Object evalBeforeSafely(MethodInvocation invocation, String expr) {
        try {
            return spExprParser.parseExpression(invocation, null, false, expr);
        } catch (RuntimeException ex) {
            logger.warn("Failed to evaluate before snapshot expression '{}': {}", expr, ex.getMessage(), ex);
            return null;
        }
    }

    @Nullable
    private Object evalAfterSafely(MethodInvocation invocation, @Nullable Object result, boolean hasResult, String expr) {
        try {
            return spExprParser.parseExpression(invocation, result, hasResult, expr);
        } catch (RuntimeException ex) {
            logger.warn("Failed to evaluate after snapshot expression '{}': {}", expr, ex.getMessage(), ex);
            return null;
        }
    }

    @Nullable
    private Object invokeSupplierSafely(Supplier<Object> supplier) {
        try {
            return supplier.get();
        } catch (RuntimeException ex) {
            logger.warn("Failed to invoke before snapshot supplier: {}", ex.getMessage(), ex);
            return null;
        }
    }

    @Nullable
    private Object invokeAfterFunctionSafely(Function<Object, Object> function, @Nullable Object result) {
        try {
            return function.apply(result);
        } catch (RuntimeException ex) {
            logger.warn("Failed to invoke after snapshot function: {}", ex.getMessage(), ex);
            return null;
        }
    }

    private List<FieldDiff> computeDiffSafely(@Nullable Object previousContent,
                                              @Nullable Object currentContent,
                                              DiffSpec diffSpec) {
        try {
            DiffOptions effectiveOptions = diffOptions.mergeIgnoreFields(diffSpec.getIgnoreFields());
            return diffEngine.diff(previousContent, currentContent, effectiveOptions);
        } catch (RuntimeException ex) {
            logger.warn("Failed to compute operation log diff: {}", ex.getMessage(), ex);
            return Collections.emptyList();
        }
    }

    private String formatDiffSafely(List<FieldDiff> diffs) {
        if (diffs == null || diffs.isEmpty()) {
            return "";
        }
        try {
            return diffFormatter.format(diffs);
        } catch (RuntimeException ex) {
            logger.warn("Failed to format operation log diff: {}", ex.getMessage(), ex);
            return "";
        }
    }

    private Operator getOperator() {
        return Optional.ofNullable(operatorService)
                .map(OperatorService::getOperator)
                .orElseGet(Operator::new);
    }

    private boolean isSuccess(@Nullable Throwable throwable, @Nullable Object result) {
        return operationResultAnalyzerService == null
                ? throwable == null
                : operationResultAnalyzerService.isSuccess(throwable, result);
    }

    /**
     * Built-in {@link OperationLogCallbackHandler} for AOP {@link MethodInvocationOperationLogCallback}.
     */
    private final class MethodInvocationCallbackHandler implements OperationLogCallbackHandler {

        @Override
        public boolean supports(OperationLogCallback<?, ?> callback) {
            return callback instanceof MethodInvocationOperationLogCallback<?, ?>;
        }

        @Override
        public MethodInvocation resolveInvocation(OperationLogCallback<?, ?> callback) {
            return ((MethodInvocationOperationLogCallback<?, ?>) callback).getInvocation();
        }

        @Override
        public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
            MethodInvocation invocation = ((MethodInvocationOperationLogCallback<?, ?>) callback).getInvocation();
            Class<?> targetClass = invocation.getThis() != null
                    ? ClassUtils.getUserClass(invocation.getThis())
                    : invocation.getMethod().getDeclaringClass();
            OperationLogMetadata metadata = annotationParser.parse(invocation.getMethod(), targetClass);
            if (metadata == null) {
                throw new IllegalStateException("Missing @OperationLog annotation on method: " + invocation.getMethod());
            }
            BizCategory bizCategory = metadata.bizCategory();
            String bizTargetExpr = metadata.bizTarget();
            String bizTarget = spExprParser.referencesResult(bizTargetExpr)
                    ? null
                    : spExprParser.parseString(new SpelEvaluationTarget(invocation, null, bizTargetExpr));
            String bizNoExpr = metadata.bizNo();
            String bizNo = spExprParser.referencesResult(bizNoExpr)
                    ? null
                    : spExprParser.parseString(new SpelEvaluationTarget(invocation, null, bizNoExpr));
            DiffSpec diffSpec = DiffSpec.declarative(metadata.before(), metadata.after(), metadata.ignoreFields());
            return new OperationLogInfo(bizCategory, metadata.bizCategoryCode(), bizTarget, bizTargetExpr, bizNo, bizNoExpr, diffSpec);
        }

        @Override
        public boolean hasBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
            return StringUtils.isNotBlank(info.getDiffSpec().getBeforeExpr());
        }

        @Override
        @Nullable
        public Object resolveBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
            MethodInvocation invocation = ((MethodInvocationOperationLogCallback<?, ?>) callback).getInvocation();
            return evalBeforeSafely(invocation, info.getDiffSpec().getBeforeExpr());
        }

        @Override
        @Nullable
        public Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                    @Nullable Object result, boolean succeeded) {
            DiffSpec diffSpec = info.getDiffSpec();
            if (StringUtils.isBlank(diffSpec.getAfterExpr())) {
                return null;
            }
            MethodInvocation invocation = ((MethodInvocationOperationLogCallback<?, ?>) callback).getInvocation();
            return evalAfterSafely(invocation, result, succeeded, diffSpec.getAfterExpr());
        }
    }

    /**
     * Built-in {@link OperationLogCallbackHandler} for programmatic {@link SimpleOperationLogCallback}.
     */
    private final class SimpleCallbackHandler implements OperationLogCallbackHandler {

        @Override
        public boolean supports(OperationLogCallback<?, ?> callback) {
            return callback instanceof SimpleOperationLogCallback<?, ?>;
        }

        @Override
        public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
            SimpleOperationLogCallback<?, ?> simpleCallback = (SimpleOperationLogCallback<?, ?>) callback;
            DiffSpec diffSpec = simpleCallback.getDiffSpec();
            String bizNo = simpleCallback.getBizNo() == null ? null : String.valueOf(simpleCallback.getBizNo());
            return new OperationLogInfo(
                    simpleCallback.getBizCategory(),
                    simpleCallback.getBizCategoryCode(),
                    simpleCallback.getBizTarget(),
                    null,
                    bizNo,
                    null,
                    diffSpec
            );
        }

        @Override
        public boolean hasBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
            return info.getDiffSpec().getBeforeSupplier() != null;
        }

        @Override
        @Nullable
        public Object resolveBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
            Supplier<Object> beforeSupplier = info.getDiffSpec().getBeforeSupplier();
            return beforeSupplier == null ? null : invokeSupplierSafely(beforeSupplier);
        }

        @Override
        @Nullable
        public Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                    @Nullable Object result, boolean succeeded) {
            Function<Object, Object> afterFunction = info.getDiffSpec().getAfterFunction();
            return afterFunction == null ? null : invokeAfterFunctionSafely(afterFunction, result);
        }
    }
}
