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

    private volatile OperatorService operatorService;

    private volatile LogRecordPersistenceService logRecordPersistenceService;

    private volatile OperationResultAnalyzerService operationResultAnalyzerService;

    private volatile DiffEngine diffEngine = new DefaultDiffEngine();

    private volatile DiffFormatter diffFormatter = new DefaultTextDiffFormatter();

    private volatile DiffOptions diffOptions = DiffOptions.defaults();

    private volatile boolean diffOnFailure = false;

    private final Object spelParserMonitor = new Object();

    private volatile @Nullable BeanFactory beanFactory;

    private volatile OperationLogSpelParser spExprParser;

    private volatile EndpointResolver endpointResolver;

    private volatile OperationLogMetadataParser annotationParser;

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
        synchronized (this.spelParserMonitor) {
            this.beanFactory = beanFactory;
            this.spExprParser.setBeanFactory(beanFactory);
        }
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
     * Preserves any {@link BeanFactory} already injected via {@link #setBeanFactory(BeanFactory)}.
     *
     * @param spelParser the SpEL parser to use (must not be {@code null})
     */
    public void setSpelParser(OperationLogSpelParser spelParser) {
        Objects.requireNonNull(spelParser, "spelParser must not be null");
        synchronized (this.spelParserMonitor) {
            if (this.beanFactory != null) {
                spelParser.setBeanFactory(this.beanFactory);
            }
            this.spExprParser = spelParser;
        }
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

    private ExecutionConfig captureConfig() {
        return new ExecutionConfig(
                this.operatorService,
                this.logRecordPersistenceService,
                this.operationResultAnalyzerService,
                this.diffEngine,
                this.diffFormatter,
                this.diffOptions,
                this.diffOnFailure,
                this.spExprParser,
                this.endpointResolver,
                this.annotationParser,
                this.logRecordCustomizers,
                this.callbackHandlers
        );
    }

    @Override
    public final <T, E extends Throwable> T execute(OperationLogCallback<T, E> operationLogCallback) throws E {
        Assert.notNull(operationLogCallback, "Callback instance must not be null");
        return doExecute(operationLogCallback);
    }

    @SuppressWarnings("unchecked")
    protected <T, E extends Throwable> T doExecute(OperationLogCallback<T, E> operationLogCallback) throws E {
        ExecutionConfig config = captureConfig();
        OperationLogContextStrategy strategy = this.contextStrategy;
        OperationLogContextStrategy effectiveStrategy = strategy != null
                ? strategy
                : OperationLogSynchronizationManager.getDefaultStrategy();
        boolean pushStrategy = strategy != null || OperationLogSynchronizationManager.hasActiveStrategy();
        OperationLogContext parent = effectiveStrategy.getContext();
        OperationLogContext context = new OperationLogContextSupport(parent);
        boolean pushed = false;
        effectiveStrategy.setContext(context);
        E targetThrowable = null;
        T result = null;
        StopWatch stopWatch = new StopWatch();
        boolean preProcessCompleted = false;
        OperationLogCallbackHandler handler = null;
        MethodInvocation invocation = null;
        try {
            if (pushStrategy) {
                OperationLogSynchronizationManager.pushStrategy(effectiveStrategy);
                pushed = true;
            }
            handler = resolveCallbackHandler(operationLogCallback, config);
            invocation = handler.resolveInvocation(operationLogCallback);
            preProcessBeforeTargetExecution(handler, operationLogCallback, context, config);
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
            unBind(effectiveStrategy, pushed);
        }

        if (preProcessCompleted) {
            postProcessSafely(handler, operationLogCallback,
                    new MethodInvocationResult(invocation, result, targetThrowable, stopWatch), context, config);
        }

        if (targetThrowable != null) {
            throw targetThrowable;
        }
        return result;
    }

    private void unBind(OperationLogContextStrategy effectiveStrategy, boolean pushed) {
        try {
            effectiveStrategy.clearContext();
        } finally {
            if (pushed) {
                OperationLogSynchronizationManager.popStrategy();
            }
        }
    }

    private OperationLogCallbackHandler resolveCallbackHandler(OperationLogCallback<?, ?> callback,
                                                               ExecutionConfig config) {
        for (OperationLogCallbackHandler handler : config.callbackHandlers()) {
            if (handler.supports(callback)) {
                return handler;
            }
        }
        throw new IllegalStateException("Unsupported OperationLogCallback: " + callback.getClass().getName());
    }

    private void preProcessBeforeTargetExecution(OperationLogCallbackHandler handler,
                                                 OperationLogCallback<?, ?> callback,
                                                 OperationLogContext context,
                                                 ExecutionConfig config) {
        OperationLogInfo info = handler instanceof SnapshotAwareCallbackHandler snapshotAware
                ? snapshotAware.resolveInfo(callback, context, config)
                : handler.resolveInfo(callback, context);
        if (info == null) {
            throw new IllegalStateException("OperationLogCallbackHandler returned null OperationLogInfo for: "
                    + callback.getClass().getName());
        }
        context.setAttribute(OPERATION_LOG_INFO, info);
        if (config.diffOptions().enabled() && handler.hasBefore(callback, info)) {
            Object previousContent = resolveBeforeSafely(handler, callback, info, config);
            context.setAttribute(PREVIOUS_CONTENT, previousContent);
        }
    }

    private void postProcessSafely(OperationLogCallbackHandler handler,
                                   OperationLogCallback<?, ?> callback,
                                   MethodInvocationResult invocationResult,
                                   OperationLogContext context,
                                   ExecutionConfig config) {
        try {
            LogRecord logRecord = encapsulateLogRecord(handler, callback, invocationResult, context, config);
            applyCustomizersSafely(logRecord, context, config);
            LogRecordPersistenceService persistenceService = config.logRecordPersistenceService();
            if (persistenceService != null) {
                persistenceService.persist(logRecord);
            }
        } catch (Exception ex) {
            // Never let operation-log persistence failures mask the original business exception or break the call.
            logger.error("Failed to record or persist operation log: {}", ex.getMessage(), ex);
        } catch (Error err) {
            logger.error("Fatal error while recording or persisting operation log: {}", err.getMessage(), err);
            Throwable businessThrowable = invocationResult.getThrowable();
            if (businessThrowable == null) {
                throw err;
            }
            if (err != businessThrowable) {
                businessThrowable.addSuppressed(err);
            }
        }
    }

    private LogRecord encapsulateLogRecord(OperationLogCallbackHandler handler,
                                           OperationLogCallback<?, ?> callback,
                                           MethodInvocationResult invocationResult,
                                           OperationLogContext context,
                                           ExecutionConfig config) {
        Object result = invocationResult.getResult();
        Throwable throwable = invocationResult.getThrowable();
        StopWatch performance = invocationResult.getPerformance();
        MethodInvocation invocation = invocationResult.getMethodInvocation();

        OperationLogInfo info = (OperationLogInfo) context.getAttribute(OPERATION_LOG_INFO);
        boolean isSuccess = isSuccess(throwable, result, config.operationResultAnalyzerService());

        OperationLogSpelParser spelParser = config.spExprParser();
        // Support deferred #result-based bizTarget / bizNo evaluation (e.g. CREATE returning generated ID).
        String bizTarget = info.getBizTarget();
        if (bizTarget == null && invocation != null && spelParser.referencesResult(info.getBizTargetExpr()) && throwable == null) {
            Object resolved = spelParser.parseExpression(invocation, result, true, info.getBizTargetExpr());
            bizTarget = resolved == null ? null : String.valueOf(resolved);
        }
        String bizNo = info.getBizNo();
        if (bizNo == null && invocation != null && spelParser.referencesResult(info.getBizNoExpr()) && throwable == null) {
            Object resolved = spelParser.parseExpression(invocation, result, true, info.getBizNoExpr());
            bizNo = resolved == null ? null : String.valueOf(resolved);
        }

        DiffOptions diffOpts = config.diffOptions();
        boolean evalOnFailure = config.diffOnFailure();
        Object previousContent = diffOpts.enabled() ? context.getAttribute(PREVIOUS_CONTENT) : null;
        Object currentContent = diffOpts.enabled() ? context.getAttribute(CURRENT_CONTENT) : null;
        boolean explicitAfter = Boolean.TRUE.equals(context.getAttribute(HAS_CURRENT_CONTENT));

        DiffSpec diffSpec = info.getDiffSpec();
        boolean shouldEvaluateAfter = diffOpts.enabled() && !explicitAfter && (isSuccess || evalOnFailure);
        if (shouldEvaluateAfter) {
            currentContent = resolveAfterSafely(handler, callback, info, result, isSuccess, config);
        }

        List<FieldDiff> contentDiff = Collections.emptyList();
        String contentDiffText = "";
        boolean shouldDiff = diffOpts.enabled()
                && (isSuccess || evalOnFailure)
                && (previousContent != null || currentContent != null);
        if (shouldDiff) {
            contentDiff = computeDiffSafely(previousContent, currentContent, diffSpec, diffOpts, config.diffEngine());
            contentDiffText = formatDiffSafely(contentDiff, config.diffFormatter());
        }

        Operator operator = getOperator(config.operatorService());
        Class<?> targetClass = (invocation != null && invocation.getThis() != null)
                ? ClassUtils.getUserClass(invocation.getThis())
                : null;
        EndpointResolver resolver = config.endpointResolver();
        String requestMapping = Optional.ofNullable(invocation)
                .map(MethodInvocation::getMethod)
                .map(method -> resolver.resolve(method, targetClass))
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

    private void applyCustomizersSafely(LogRecord logRecord, OperationLogContext context, ExecutionConfig config) {
        List<LogRecordCustomizer> customizers = config.logRecordCustomizers();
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
                                       OperationLogInfo info,
                                       ExecutionConfig config) {
        try {
            return handler instanceof SnapshotAwareCallbackHandler snapshotAware
                    ? snapshotAware.resolveBefore(callback, info, config)
                    : handler.resolveBefore(callback, info);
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
                                      boolean succeeded,
                                      ExecutionConfig config) {
        try {
            return handler instanceof SnapshotAwareCallbackHandler snapshotAware
                    ? snapshotAware.resolveAfter(callback, info, result, succeeded, config)
                    : handler.resolveAfter(callback, info, result, succeeded);
        } catch (RuntimeException ex) {
            logger.warn("Failed to resolve after snapshot for callback '{}': {}",
                    callback.getClass().getName(), ex.getMessage(), ex);
            return null;
        }
    }

    @Nullable
    private Object evalBeforeSafely(OperationLogSpelParser spelParser, MethodInvocation invocation, String expr) {
        try {
            return spelParser.parseExpression(invocation, null, false, expr);
        } catch (RuntimeException ex) {
            logger.warn("Failed to evaluate before snapshot expression '{}': {}", expr, ex.getMessage(), ex);
            return null;
        }
    }

    @Nullable
    private Object evalAfterSafely(OperationLogSpelParser spelParser, MethodInvocation invocation,
                                   @Nullable Object result, boolean hasResult, String expr) {
        try {
            return spelParser.parseExpression(invocation, result, hasResult, expr);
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
                                              DiffSpec diffSpec,
                                              DiffOptions diffOptions,
                                              DiffEngine diffEngine) {
        try {
            DiffOptions effectiveOptions = diffOptions.mergeIgnoreFields(diffSpec.getIgnoreFields());
            return diffEngine.diff(previousContent, currentContent, effectiveOptions);
        } catch (RuntimeException ex) {
            logger.warn("Failed to compute operation log diff: {}", ex.getMessage(), ex);
            return Collections.emptyList();
        }
    }

    private String formatDiffSafely(List<FieldDiff> diffs, DiffFormatter diffFormatter) {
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

    private Operator getOperator(@Nullable OperatorService operatorService) {
        return Optional.ofNullable(operatorService)
                .map(OperatorService::getOperator)
                .orElseGet(Operator::new);
    }

    private boolean isSuccess(@Nullable Throwable throwable,
                              @Nullable Object result,
                              @Nullable OperationResultAnalyzerService analyzerService) {
        return analyzerService == null
                ? throwable == null
                : analyzerService.isSuccess(throwable, result);
    }

    private record ExecutionConfig(
            @Nullable OperatorService operatorService,
            @Nullable LogRecordPersistenceService logRecordPersistenceService,
            @Nullable OperationResultAnalyzerService operationResultAnalyzerService,
            DiffEngine diffEngine,
            DiffFormatter diffFormatter,
            DiffOptions diffOptions,
            boolean diffOnFailure,
            OperationLogSpelParser spExprParser,
            EndpointResolver endpointResolver,
            OperationLogMetadataParser annotationParser,
            List<LogRecordCustomizer> logRecordCustomizers,
            List<OperationLogCallbackHandler> callbackHandlers
    ) {}

    private interface SnapshotAwareCallbackHandler extends OperationLogCallbackHandler {

        OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback,
                                     OperationLogContext context,
                                     ExecutionConfig config);

        @Nullable
        default Object resolveBefore(OperationLogCallback<?, ?> callback,
                                     OperationLogInfo info,
                                     ExecutionConfig config) {
            return null;
        }

        @Nullable
        default Object resolveAfter(OperationLogCallback<?, ?> callback,
                                    OperationLogInfo info,
                                    @Nullable Object result,
                                    boolean succeeded,
                                    ExecutionConfig config) {
            return null;
        }
    }

    /**
     * Built-in {@link OperationLogCallbackHandler} for AOP {@link MethodInvocationOperationLogCallback}.
     */
    private final class MethodInvocationCallbackHandler implements SnapshotAwareCallbackHandler {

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
            return resolveInfo(callback, context, captureConfig());
        }

        @Override
        public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback,
                                            OperationLogContext context,
                                            ExecutionConfig config) {
            MethodInvocation invocation = ((MethodInvocationOperationLogCallback<?, ?>) callback).getInvocation();
            Class<?> targetClass = invocation.getThis() != null
                    ? ClassUtils.getUserClass(invocation.getThis())
                    : invocation.getMethod().getDeclaringClass();
            OperationLogMetadata metadata = config.annotationParser().parse(invocation.getMethod(), targetClass);
            if (metadata == null) {
                throw new IllegalStateException("Missing @OperationLog annotation on method: " + invocation.getMethod());
            }
            OperationLogSpelParser spelParser = config.spExprParser();
            BizCategory bizCategory = metadata.bizCategory();
            String bizTargetExpr = metadata.bizTarget();
            String bizTarget = spelParser.referencesResult(bizTargetExpr)
                    ? null
                    : spelParser.parseString(new SpelEvaluationTarget(invocation, null, bizTargetExpr));
            String bizNoExpr = metadata.bizNo();
            String bizNo = spelParser.referencesResult(bizNoExpr)
                    ? null
                    : spelParser.parseString(new SpelEvaluationTarget(invocation, null, bizNoExpr));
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
            return resolveBefore(callback, info, captureConfig());
        }

        @Override
        @Nullable
        public Object resolveBefore(OperationLogCallback<?, ?> callback,
                                    OperationLogInfo info,
                                    ExecutionConfig config) {
            MethodInvocation invocation = ((MethodInvocationOperationLogCallback<?, ?>) callback).getInvocation();
            return evalBeforeSafely(config.spExprParser(), invocation, info.getDiffSpec().getBeforeExpr());
        }

        @Override
        @Nullable
        public Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                    @Nullable Object result, boolean succeeded) {
            return resolveAfter(callback, info, result, succeeded, captureConfig());
        }

        @Override
        @Nullable
        public Object resolveAfter(OperationLogCallback<?, ?> callback,
                                   OperationLogInfo info,
                                   @Nullable Object result,
                                   boolean succeeded,
                                   ExecutionConfig config) {
            DiffSpec diffSpec = info.getDiffSpec();
            if (StringUtils.isBlank(diffSpec.getAfterExpr())) {
                return null;
            }
            MethodInvocation invocation = ((MethodInvocationOperationLogCallback<?, ?>) callback).getInvocation();
            return evalAfterSafely(config.spExprParser(), invocation, result, succeeded, diffSpec.getAfterExpr());
        }
    }

    /**
     * Built-in {@link OperationLogCallbackHandler} for programmatic {@link SimpleOperationLogCallback}.
     */
    private final class SimpleCallbackHandler implements SnapshotAwareCallbackHandler {

        @Override
        public boolean supports(OperationLogCallback<?, ?> callback) {
            return callback instanceof SimpleOperationLogCallback<?, ?>;
        }

        @Override
        public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
            return resolveInfo(callback, context, captureConfig());
        }

        @Override
        public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback,
                                            OperationLogContext context,
                                            ExecutionConfig config) {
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
            return resolveBefore(callback, info, captureConfig());
        }

        @Override
        @Nullable
        public Object resolveBefore(OperationLogCallback<?, ?> callback,
                                    OperationLogInfo info,
                                    ExecutionConfig config) {
            Supplier<Object> beforeSupplier = info.getDiffSpec().getBeforeSupplier();
            return beforeSupplier == null ? null : invokeSupplierSafely(beforeSupplier);
        }

        @Override
        @Nullable
        public Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                    @Nullable Object result, boolean succeeded) {
            return resolveAfter(callback, info, result, succeeded, captureConfig());
        }

        @Override
        @Nullable
        public Object resolveAfter(OperationLogCallback<?, ?> callback,
                                   OperationLogInfo info,
                                   @Nullable Object result,
                                   boolean succeeded,
                                   ExecutionConfig config) {
            Function<Object, Object> afterFunction = info.getDiffSpec().getAfterFunction();
            return afterFunction == null ? null : invokeAfterFunctionSafely(afterFunction, result);
        }
    }
}
