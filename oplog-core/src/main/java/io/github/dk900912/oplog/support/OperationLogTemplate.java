package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.context.OperationLogContext;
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
import io.github.dk900912.oplog.parser.RequestMappingParser;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperationResultAnalyzerService;
import io.github.dk900912.oplog.service.OperatorService;
import io.github.dk900912.oplog.support.diff.DefaultDiffEngine;
import io.github.dk900912.oplog.support.diff.DefaultTextDiffFormatter;
import io.github.dk900912.oplog.support.diff.DiffEngine;
import io.github.dk900912.oplog.support.diff.DiffFormatter;
import io.github.dk900912.oplog.support.diff.DiffOptions;
import io.github.dk900912.oplog.support.diff.DiffSpec;
import io.github.dk900912.oplog.support.diff.FieldDiff;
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

    private final OperationLogSpelParser spExprParser;

    private final RequestMappingParser requestMappingParser;

    private final OperationLogMetadataParser annotationParser;

    private final String tenant;

    public OperationLogTemplate(String tenant) {
        this.spExprParser = new OperationLogSpelParser();
        this.requestMappingParser = new RequestMappingParser();
        this.annotationParser = new OperationLogMetadataParser();
        this.tenant = tenant;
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

    @Override
    public final <T, E extends Throwable> T execute(OperationLogCallback<T, E> operationLogCallback) throws E {
        Assert.notNull(operationLogCallback, "Callback instance must not be null");
        return doExecute(operationLogCallback);
    }

    @SuppressWarnings("unchecked")
    protected <T, E extends Throwable> T doExecute(OperationLogCallback<T, E> operationLogCallback) throws E {
        OperationLogContext context = bind();
        E targetThrowable = null;
        T result = null;
        StopWatch stopWatch = new StopWatch();
        boolean preProcessCompleted = false;
        try {
            preProcessBeforeTargetExecution(operationLogCallback, context);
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
            unBind();
        }

        if (preProcessCompleted) {
            postProcessSafely(new MethodInvocationResult(operationLogCallback, result, targetThrowable, stopWatch), context);
        }

        if (targetThrowable != null) {
            throw targetThrowable;
        }
        return result;
    }

    private OperationLogContext bind() {
        OperationLogContext parent = OperationLogSynchronizationManager.getContext();
        OperationLogContext context = new OperationLogContextSupport(parent);
        OperationLogSynchronizationManager.register(context);
        return context;
    }

    private void unBind() {
        OperationLogSynchronizationManager.clear();
    }

    private <T, E extends Throwable> void preProcessBeforeTargetExecution(OperationLogCallback<T, E> callback,
                                                                           OperationLogContext context) {
        OperationLogInfo info;
        Object previousContent = null;
        boolean hasPrevious = false;

        if (callback instanceof MethodInvocationOperationLogCallback<?, ?> methodCallback) {
            MethodInvocation invocation = methodCallback.getInvocation();
            Class<?> targetClass = invocation.getThis() != null ? ClassUtils.getUserClass(invocation.getThis()) : invocation.getMethod().getDeclaringClass();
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
            info = new OperationLogInfo(bizCategory, bizTarget, bizTargetExpr, bizNo, bizNoExpr, diffSpec);

            if (diffOptions.enabled() && StringUtils.isNotBlank(diffSpec.getBeforeExpr())) {
                previousContent = evalBeforeSafely(invocation, diffSpec.getBeforeExpr());
                hasPrevious = true;
            }
        } else if (callback instanceof SimpleOperationLogCallback<?, ?> simpleCallback) {
            DiffSpec diffSpec = simpleCallback.getDiffSpec();
            String bizNo = simpleCallback.getBizNo() == null ? null : String.valueOf(simpleCallback.getBizNo());
            info = new OperationLogInfo(
                    simpleCallback.getBizCategory(),
                    simpleCallback.getBizTarget(),
                    bizNo,
                    null,
                    diffSpec
            );
            Supplier<Object> beforeSupplier = diffSpec.getBeforeSupplier();
            if (diffOptions.enabled() && beforeSupplier != null) {
                previousContent = invokeSupplierSafely(beforeSupplier);
                hasPrevious = true;
            }
        } else {
            throw new IllegalStateException("Unsupported OperationLogCallback: " + callback.getClass().getName());
        }

        context.setAttribute(OPERATION_LOG_INFO, info);
        if (hasPrevious) {
            context.setAttribute(PREVIOUS_CONTENT, previousContent);
        }
    }

    private void postProcessSafely(MethodInvocationResult invocationResult, OperationLogContext context) {
        try {
            LogRecord logRecord = encapsulateLogRecord(invocationResult, context);
            if (logRecordPersistenceService != null) {
                logRecordPersistenceService.persist(logRecord);
            }
        } catch (Throwable ex) {
            // Never let operation-log persistence failures mask the original business exception or break the call.
            logger.error("Failed to record or persist operation log: {}", ex.getMessage(), ex);
        }
    }

    private LogRecord encapsulateLogRecord(MethodInvocationResult invocationResult, OperationLogContext context) {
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
            if (invocation != null && StringUtils.isNotBlank(diffSpec.getAfterExpr())) {
                currentContent = evalAfterSafely(invocation, result, throwable == null, diffSpec.getAfterExpr());
            } else {
                Function<Object, Object> afterFunction = diffSpec.getAfterFunction();
                if (afterFunction != null) {
                    currentContent = invokeAfterFunctionSafely(afterFunction, result);
                }
            }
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
                .map(method -> requestMappingParser.parse(method, targetClass))
                .orElse(null);

        return LogRecord.builder()
                .withBizNo(bizNo)
                .withOperationCategory(info.getBizCategory())
                .withOperationTarget(bizTarget)
                .withPreviousContent(previousContent)
                .withCurrentContent(currentContent)
                .withContentDiff(contentDiff)
                .withContentDiffText(contentDiffText)
                .withTenant(this.tenant)
                .withOperatorId(operator.getOperatorId())
                .withOperatorName(operator.getOperatorName())
                .withRequestMapping(requestMapping)
                .withOperationResult(isSuccess)
                .withOperationTime(LocalDateTime.now())
                .withTargetExecutionTime(performance.getTotalTimeMillis())
                .build();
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
}
