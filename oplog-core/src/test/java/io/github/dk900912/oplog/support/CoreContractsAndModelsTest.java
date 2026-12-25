package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.advisor.OperationLogPointcutAdvisor;
import io.github.dk900912.oplog.advisor.advice.OperationLogInterceptor;
import io.github.dk900912.oplog.advisor.pointcut.OperationLogPointcut;
import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.constant.Constants;
import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.context.OperationLogContextStrategy;
import io.github.dk900912.oplog.context.OperationLogDiffContext;
import io.github.dk900912.oplog.context.OperationLogSynchronizationManager;
import io.github.dk900912.oplog.diff.ChangeType;
import io.github.dk900912.oplog.diff.DefaultDiffEngine;
import io.github.dk900912.oplog.diff.DiffField;
import io.github.dk900912.oplog.diff.DiffIgnore;
import io.github.dk900912.oplog.diff.DiffKey;
import io.github.dk900912.oplog.diff.DiffOptions;
import io.github.dk900912.oplog.diff.DiffSpec;
import io.github.dk900912.oplog.diff.FieldDiff;
import io.github.dk900912.oplog.diff.MaskType;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.MethodInvocationResult;
import io.github.dk900912.oplog.model.OperationLogInfo;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.model.SpelEvaluationTarget;
import io.github.dk900912.oplog.parser.EndpointResolver;
import io.github.dk900912.oplog.parser.OperationLogSpelParser;
import io.github.dk900912.oplog.parser.OperationLogMetadataParser;
import io.github.dk900912.oplog.parser.RequestMappingParser;
import io.github.dk900912.oplog.service.impl.DefaultLogRecordPersistenceService;
import io.github.dk900912.oplog.service.impl.DefaultOperationResultAnalyzerService;
import io.github.dk900912.oplog.service.impl.DefaultOperatorService;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AliasFor;
import org.springframework.util.StopWatch;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CoreContractsAndModelsTest {

    @Test
    void shouldVerifyAllModelsAndDefaults() {
        // BizCategory descriptions must be non-blank and unique, and CUSTOM must exist
        Set<String> descriptions = new HashSet<>();
        for (BizCategory category : BizCategory.values()) {
            assertThat(category.getDescription()).isNotBlank();
            assertThat(descriptions.add(category.getDescription())).isTrue();
        }
        assertThat(BizCategory.valueOf("CUSTOM")).isSameAs(BizCategory.CUSTOM);

        // Operator constructors, setters, builder, toString
        Operator op1 = new Operator();
        op1.setOperatorId("id1");
        op1.setOperatorName("Alice");
        op1.setIp("10.0.0.1");
        Operator op2 = Operator.builder().withOperatorId("id2").withOperatorName("Bob").withIp("10.0.0.2").build();
        Operator op3 = new Operator("id3", "Carol", "10.0.0.3");
        assertThat(op1.getOperatorId()).isEqualTo("id1");
        assertThat(op1.getOperatorName()).isEqualTo("Alice");
        assertThat(op1.getIp()).isEqualTo("10.0.0.1");
        assertThat(op1.toString()).contains("id1", "Alice", "10.0.0.1");
        assertThat(op2.getOperatorId()).isEqualTo("id2");
        assertThat(op2.getOperatorName()).isEqualTo("Bob");
        assertThat(op2.getIp()).isEqualTo("10.0.0.2");
        assertThat(op3.getIp()).isEqualTo("10.0.0.3");

        // LogRecord default contentDiff & extensions match builder & all fields round-trip
        LogRecord blank = new LogRecord();
        assertThat(blank.getContentDiff()).isEmpty();
        assertThat(blank.getErrorMessage()).isNull();
        assertThat(blank.getExtensions()).isEmpty();
        blank.putExtension(null, "ignored")
                .putExtension("   ", "ignored")
                .putExtension("traceId", "tr-1");
        assertThat(blank.getExtensions()).containsEntry("traceId", "tr-1").hasSize(1);
        blank.setExtensions(null);
        assertThat(blank.getExtensions()).isEmpty();

        assertThat(blank.getOperationLogId()).isNull();
        assertThat(blank.getOperationCategoryCode()).isNull();
        assertThat(blank.effectiveCategoryCode()).isNull();
        blank.setOperationCategory(BizCategory.CREATE);
        assertThat(blank.effectiveCategoryCode()).isEqualTo("CREATE");
        blank.setOperationCategoryCode("   ");
        assertThat(blank.effectiveCategoryCode()).isEqualTo("CREATE");
        blank.setOperationCategoryCode("APPROVE");
        assertThat(blank.effectiveCategoryCode()).isEqualTo("APPROVE");
        blank.setOperationCategory(null);
        blank.setOperationCategoryCode(null);

        Map<String, Object> sourceExt = new java.util.LinkedHashMap<>();
        sourceExt.put("source", "api");
        LocalDateTime now = LocalDateTime.now();
        LogRecord built = LogRecord.builder()
                .withOperationLogId("log-1")
                .withTenant("t1")
                .withOperatorId("u1")
                .withOperatorName("Alice")
                .withOperatorIp("127.0.0.1")
                .withOperationTarget("ORDER")
                .withOperationCategory(BizCategory.UPDATE)
                .withOperationCategoryCode("DEPLOY")
                .withBizNo("42")
                .withOperationResult(true)
                .withRequestMapping("PUT /orders/42")
                .withOperationTime(now)
                .withTargetExecutionTime(12L)
                .withPreviousContent("SECRET_PREV")
                .withCurrentContent("SECRET_CURR")
                .withContentDiffText("changed")
                .withErrorMessage("boom")
                .withExtensions(sourceExt)
                .withExtension("traceId", "tr-42")
                .withExtension(" ", "skip")
                .build();
        sourceExt.put("mutated", true);
        assertThat(built.getOperationLogId()).isEqualTo("log-1");
        assertThat(built.getOperatorIp()).isEqualTo("127.0.0.1");
        assertThat(built.getOperationTime()).isEqualTo(now);
        assertThat(built.getTargetExecutionTime()).isEqualTo(12L);
        assertThat(built.getRequestMapping()).isEqualTo("PUT /orders/42");
        assertThat(built.getErrorMessage()).isEqualTo("boom");
        assertThat(built.getOperationCategoryCode()).isEqualTo("DEPLOY");
        assertThat(built.effectiveCategoryCode()).isEqualTo("DEPLOY");
        assertThat(built.getExtensions()).containsEntry("source", "api").containsEntry("traceId", "tr-42")
                .doesNotContainKey("mutated").hasSize(2);
        assertThat(built.toString()).contains("log-1", "127.0.0.1", "DEPLOY", "changed", "boom", "traceId=tr-42")
                .doesNotContain("SECRET_PREV", "SECRET_CURR");

        // MethodInvocationResult all constructors & setters
        StopWatch sw = new StopWatch();
        MethodInvocationResult r1 = new MethodInvocationResult((MethodInvocation) null, "res", null, sw);
        assertThat(r1.getMethodInvocation()).isNull();
        assertThat(r1.getResult()).isEqualTo("res");
        assertThat(r1.getPerformance()).isSameAs(sw);
        MethodInvocationResult r2 = new MethodInvocationResult((MethodInvocation) null, "r", null, sw);
        assertThat(r2.getMethodInvocation()).isNull();
        r2.setResult("r2");
        r2.setThrowable(new RuntimeException("e"));
        r2.setPerformance(new StopWatch());
        assertThat(r2.getResult()).isEqualTo("r2");
        assertThat(r2.getThrowable()).hasMessage("e");

        // OperationLogInfo null DiffSpec coercion, 7-arg constructor & toString
        OperationLogInfo info = new OperationLogInfo(BizCategory.FIND, "VPC", "1", "#id", null);
        assertThat(info.getDiffSpec()).isSameAs(DiffSpec.empty());
        info.setBizCategory(BizCategory.DELETE);
        info.setBizCategoryCode("PURGE");
        info.setBizTarget("NET");
        info.setBizNo("2");
        info.setBizNoExpr("#nid");
        info.setDiffSpec(null);
        assertThat(info.getBizCategoryCode()).isEqualTo("PURGE");
        assertThat(info.getDiffSpec()).isSameAs(DiffSpec.empty());
        assertThat(info.toString()).contains("DELETE", "PURGE", "NET", "2", "DiffSpec{");

        OperationLogInfo info7 = new OperationLogInfo(
                BizCategory.CUSTOM, "APPROVE", "ORDER", "'ORDER'", "42", "#id", DiffSpec.empty());
        assertThat(info7.getBizCategory()).isEqualTo(BizCategory.CUSTOM);
        assertThat(info7.getBizCategoryCode()).isEqualTo("APPROVE");
        assertThat(info7.getBizTargetExpr()).isEqualTo("'ORDER'");
        assertThat(info7.getBizNoExpr()).isEqualTo("#id");

        // SpelEvaluationTarget getters/setters
        SpelEvaluationTarget pbi = new SpelEvaluationTarget(null, null, "x");
        pbi.setResult("res");
        pbi.setOriginParsableTarget("#x");
        assertThat(pbi.getResult()).isEqualTo("res");
        assertThat(pbi.getOriginParsableTarget()).isEqualTo("#x");

        // DiffSpec & DiffOptions filter null ignoreFields safely
        Set<String> withNull = new HashSet<>();
        withNull.add("a");
        withNull.add(null);
        withNull.add("");
        DiffSpec spec = DiffSpec.declarative("#b", "#a", withNull);
        assertThat(spec.getIgnoreFields()).containsExactly("a");
        assertThat(spec.toString()).contains("#b", "#a");
        DiffOptions opts = DiffOptions.builder().ignoreFields(withNull).build();
        assertThat(opts.ignoreFields()).containsExactly("a");
    }

    @Test
    void shouldVerifyDefaultServiceImplementations() {
        DefaultLogRecordPersistenceService persistence = new DefaultLogRecordPersistenceService();
        persistence.persist(null);
        persistence.persist(LogRecord.builder().withBizNo("1").build());

        DefaultOperationResultAnalyzerService analyzer = new DefaultOperationResultAnalyzerService();
        assertThat(analyzer.isSuccess(null, "ok")).isTrue();
        assertThat(analyzer.isSuccess(null, null)).isTrue();
        assertThat(analyzer.isSuccess(new RuntimeException(), null)).isFalse();
        assertThat(analyzer.isSuccess(new RuntimeException(), "ok")).isFalse();

        // DefaultOperatorService must return a fresh instance (no shared mutable state corruption)
        DefaultOperatorService operatorService = new DefaultOperatorService();
        Operator first = operatorService.getOperator();
        first.setOperatorId("MUTATED");
        Operator second = operatorService.getOperator();
        assertThat(second.getOperatorId()).isEqualTo("SYSTEM");
        assertThat(second.getOperatorName()).isEqualTo("system");
    }

    @Test
    void shouldVerifyPointcutAdvisorInterceptorAndMetaAnnotation() throws Throwable {
        OperationLogPointcut pointcut = new OperationLogPointcut();
        Method toStringMethod = Object.class.getDeclaredMethod("toString");
        Method plainMethod = SampleMetaTarget.class.getDeclaredMethod("plain");
        Method metaMethod = SampleMetaTarget.class.getDeclaredMethod("metaLogged", Long.class);

        assertThat(pointcut.matches(toStringMethod, SampleMetaTarget.class)).isFalse();
        assertThat(pointcut.matches(plainMethod, SampleMetaTarget.class)).isFalse();
        assertThat(pointcut.matches(metaMethod, SampleMetaTarget.class)).isTrue();

        OperationLogMetadataParser parser = new OperationLogMetadataParser();
        assertThat(parser.parse(metaMethod, SampleMetaTarget.class).bizTarget()).isEqualTo("META_TARGET");
        assertThat(parser.parse(metaMethod, null).bizTarget()).isEqualTo("META_TARGET");

        OperationLogTemplate template = new OperationLogTemplate("t");
        List<LogRecord> sink = new ArrayList<>();
        template.setLogRecordPersistenceService(sink::add);
        OperationLogInterceptor interceptor = new OperationLogInterceptor(template);
        OperationLogPointcutAdvisor advisor = new OperationLogPointcutAdvisor(pointcut, interceptor);
        assertThat(advisor.getPointcut()).isSameAs(pointcut);
        assertThat(advisor.getAdvice()).isSameAs(interceptor);

        MethodInvocation inv = simpleInvocation(new SampleMetaTarget(), metaMethod, new Object[]{9L}, () -> "done");
        assertThat(interceptor.invoke(inv)).isEqualTo("done");
        assertThat(sink).hasSize(1);
        assertThat(sink.get(0).getOperationTarget()).isEqualTo("META_TARGET");
        assertThat(sink.get(0).getBizNo()).isEqualTo("9");
        assertThat(sink.get(0).getTargetExecutionTime()).isNotNull().isGreaterThanOrEqualTo(0L);
        assertThat(sink.get(0).getOperationTime()).isNotNull();
    }

    @Test
    void shouldUnbindContextBeforePersistenceRuns() {
        AtomicReference<OperationLogContext> contextDuringPersist = new AtomicReference<>();
        AtomicReference<OperationLogContext> innerParent = new AtomicReference<>();
        OperationLogTemplate template = new OperationLogTemplate("t");

        SimpleOperationLogCallback<String, RuntimeException> innerCb =
                SimpleOperationLogCallback.<String, RuntimeException>builder()
                        .bizCategory(BizCategory.CREATE)
                        .bizTarget("AUDIT_BACKUP")
                        .bizNo("b1")
                        .action(() -> {
                            innerParent.set(OperationLogSynchronizationManager.getContext().getParent());
                            return "backed-up";
                        })
                        .build();

        template.setLogRecordPersistenceService(record -> {
            if ("OUTER".equals(record.getOperationTarget())) {
                contextDuringPersist.set(OperationLogSynchronizationManager.getContext());
                template.execute(innerCb);
            }
        });

        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("OUTER")
                .bizNo("1")
                .action(() -> "ok")
                .build());

        assertThat(contextDuringPersist.get()).isNull();
        assertThat(innerParent.get()).isNull();
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
    }

    @Test
    void shouldValidateTemplateSettersUnconfiguredServicesCallbackOverloadsAndPutAfterNull() throws Throwable {
        OperationLogTemplate template = new OperationLogTemplate("t");
        assertThatThrownBy(() -> template.setDiffEngine(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> template.setDiffFormatter(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> template.setDiffOptions(null)).isInstanceOf(NullPointerException.class);

        // Works with all optional services left null
        assertThat(template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.FIND).bizTarget("T").bizNo("1").action(() -> "ok").build()))
                .isEqualTo("ok");

        // Null bizCategory / null action rejected
        assertThatThrownBy(() -> SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizTarget("T").bizNo("1").action(() -> "ok").build())
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.FIND).bizTarget("T").bizNo("1").build())
                .isInstanceOf(NullPointerException.class);

        // putAfter(null) suppresses after supplier; normal null return with #result.id stays null
        List<LogRecord> records = new ArrayList<>();
        template.setLogRecordPersistenceService(records::add);
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("T")
                .bizNo("1")
                .before(() -> "before-val")
                .after(() -> {
                    throw new AssertionError("after supplier should be suppressed by putAfter(null)");
                })
                .action(() -> {
                    OperationLogDiffContext.putAfter(null);
                    return "ok";
                })
                .build());
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getCurrentContent()).isNull();

        // 4-arg, 5-arg, 6-arg constructors & null after Supplier builder overload
        SimpleOperationLogCallback<String, RuntimeException> cb4 =
                new SimpleOperationLogCallback<>(BizCategory.FIND, "T", "1", (DiffSpec) null) {
                    @Override
                    protected String doBizAction() {
                        return "4arg";
                    }
                };
        assertThat(template.execute(cb4)).isEqualTo("4arg");
        assertThat(template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.FIND).bizTarget("T").bizNo("1")
                .after((java.util.function.Supplier<Object>) null)
                .action(() -> "null-after")
                .build())).isEqualTo("null-after");

        // Normal null return with bizNo = #result.id & after = #result
        Method m = SampleMetaTarget.class.getDeclaredMethod("returnsNull");
        MethodInvocation inv = simpleInvocation(new SampleMetaTarget(), m, new Object[0], () -> null);
        template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(inv) {
            @Override
            public Object doWithOperationLog(OperationLogContext context) throws Throwable {
                return inv.proceed();
            }
        });
        LogRecord nullRes = records.get(records.size() - 1);
        assertThat(nullRes.isOperationResult()).isTrue();
        assertThat(nullRes.getBizNo()).isNull();
        assertThat(nullRes.getCurrentContent()).isNull();
    }

    @Test
    void shouldSupportSpelPositionalParamsAndRequestMappingDoubleSlashesAndMultiMethods() throws Exception {
        OperationLogSpelParser spEl = new OperationLogSpelParser();
        Method m = SampleMetaTarget.class.getDeclaredMethod("metaLogged", Long.class);
        MethodInvocation inv = simpleInvocation(new SampleMetaTarget(), m, new Object[]{55L}, () -> "x");
        assertThat(spEl.parseString(new SpelEvaluationTarget(inv, null, "#p0"))).isEqualTo("55");
        assertThat(spEl.parseString(new SpelEvaluationTarget(inv, null, "#a0"))).isEqualTo("55");
        assertThat(spEl.parseString(new SpelEvaluationTarget(inv, null, "#root.getClass().getSimpleName()")))
                .isEqualTo("SampleMetaTarget");

        RequestMappingParser rmParser = new RequestMappingParser();
        assertThat(rmParser).isInstanceOf(EndpointResolver.class);
        EndpointResolver resolver = rmParser;
        Method doubleSlashMethod = MultiMethodController.class.getDeclaredMethod("doubleSlash");
        assertThat(rmParser.parse(doubleSlashMethod, null)).isEqualTo("GET,POST /a/b");
        assertThat(resolver.resolve(doubleSlashMethod, null)).isEqualTo("GET,POST /a/b");
        assertThat(rmParser.parse(MultiMethodController.class.getDeclaredMethod("head")))
                .isEqualTo("HEAD /a/h");
        assertThat(rmParser.parse(MultiMethodController.class.getDeclaredMethod("options")))
                .isEqualTo("OPTIONS /a/o");
    }

    @Test
    void shouldMaskAndIgnoreInsideSingleSideNestedMapAndKeyedCollectionPojos() {
        DefaultDiffEngine engine = new DefaultDiffEngine();
        SecretItem s1 = new SecretItem(1L, "pw-1", "drop-me");
        SecretItem s2 = new SecretItem(2L, "pw-2", "drop-me-2");

        SecretContainer before = new SecretContainer(Map.of(), List.of(s1));
        SecretContainer after = new SecretContainer(Map.of("k", s2), List.of(s1, s2));

        List<FieldDiff> diffs = engine.diff(before, after);
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("map.k.password");
            assertThat(d.changeType()).isEqualTo(ChangeType.ADDED);
            assertThat(d.after()).isEqualTo("***");
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("items[id=2].password");
            assertThat(d.changeType()).isEqualTo(ChangeType.ADDED);
            assertThat(d.after()).isEqualTo("***");
        });
        assertThat(diffs).extracting(FieldDiff::path)
                .noneMatch(p -> p.endsWith("ignoredSecret"));

        // Duplicate @DiffKey fallback must STILL mask passwords and omit @DiffIgnore fields
        SecretContainer dupBefore = new SecretContainer(Map.of(), List.of(
                new SecretItem(1L, "raw-secret-a", "ign-a"),
                new SecretItem(1L, "raw-secret-b", "ign-b")));
        SecretContainer dupAfter = new SecretContainer(Map.of(), List.of(
                new SecretItem(1L, "raw-secret-c", "ign-c")));
        List<FieldDiff> dupDiffs = engine.diff(dupBefore, dupAfter);
        assertThat(dupDiffs).hasSize(1);
        assertThat(dupDiffs.get(0).toString()).doesNotContain("raw-secret-a", "raw-secret-b", "raw-secret-c", "ign-a", "ign-b", "ign-c");
        assertThat(dupDiffs.get(0).toString()).contains("***");
    }

    @Test
    void shouldManageActiveStrategyStackSafely() {
        assertThat(OperationLogSynchronizationManager.hasActiveStrategy()).isFalse();
        OperationLogSynchronizationManager.popStrategy(); // safe no-op on empty stack
        assertThatThrownBy(() -> OperationLogSynchronizationManager.pushStrategy(null))
                .isInstanceOf(NullPointerException.class);

        ThreadLocal<OperationLogContext> holder = new ThreadLocal<>();
        OperationLogContextStrategy custom = new OperationLogContextStrategy() {
            @Override
            public OperationLogContext clearContext() {
                OperationLogContext prev = holder.get();
                holder.remove();
                return prev;
            }

            @Override
            public OperationLogContext getContext() {
                return holder.get();
            }

            @Override
            public OperationLogContext setContext(OperationLogContext context) {
                OperationLogContext prev = holder.get();
                holder.set(context);
                return prev;
            }
        };

        OperationLogContext customCtx = new io.github.dk900912.oplog.context.OperationLogContextSupport(null);
        custom.setContext(customCtx);
        try {
            OperationLogSynchronizationManager.pushStrategy(custom);
            assertThat(OperationLogSynchronizationManager.hasActiveStrategy()).isTrue();
            assertThat(OperationLogSynchronizationManager.getContext()).isSameAs(customCtx);
        } finally {
            OperationLogSynchronizationManager.popStrategy();
            custom.clearContext();
        }
        assertThat(OperationLogSynchronizationManager.hasActiveStrategy()).isFalse();
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
    }

    @Test
    void shouldLoadCustomContextStrategyViaSystemPropertyInIsolatedClassLoader() throws Exception {
        String prev = System.getProperty(Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY);
        try {
            // 1. Whitespace-padded default
            System.setProperty(Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY, "  THREAD_LOCAL  ");
            Class<?> mgr1 = loadIsolatedManager();
            assertThat(mgr1.getMethod("getContext").invoke(null)).isNull();

            // 2. Valid custom strategy
            System.setProperty(Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY, CustomStrategy.class.getName());
            Class<?> mgr2 = loadIsolatedManager();
            assertThat(mgr2.getMethod("getContext").invoke(null)).isNull();

            // 3. Invalid class name (nonexistent)
            System.setProperty(Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY, "no.such.Strategy");
            assertThatThrownBy(this::loadIsolatedManager)
                    .hasCauseInstanceOf(IllegalStateException.class);

            // 4. Class not implementing OperationLogContextStrategy
            System.setProperty(Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY, String.class.getName());
            assertThatThrownBy(this::loadIsolatedManager)
                    .hasCauseInstanceOf(IllegalStateException.class);
        } finally {
            if (prev == null) {
                System.clearProperty(Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY);
            } else {
                System.setProperty(Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY, prev);
            }
        }
    }

    private Class<?> loadIsolatedManager() throws Exception {
        URL classesUrl = OperationLogSynchronizationManager.class.getProtectionDomain().getCodeSource().getLocation();
        URLClassLoader cl = new URLClassLoader(new URL[]{classesUrl}, getClass().getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(OperationLogSynchronizationManager.class.getName())
                        || name.equals("io.github.dk900912.oplog.context.ThreadLocalOperationLogContextStrategy")) {
                    Class<?> c = findClass(name);
                    if (resolve) {
                        resolveClass(c);
                    }
                    return c;
                }
                return super.loadClass(name, resolve);
            }
        };
        Class<?> clazz = cl.loadClass(OperationLogSynchronizationManager.class.getName());
        // Force static initializer
        Class.forName(clazz.getName(), true, cl);
        return clazz;
    }

    public static class CustomStrategy implements OperationLogContextStrategy {
        @Override
        public OperationLogContext clearContext() {
            return null;
        }

        @Override
        public OperationLogContext getContext() {
            return null;
        }

        @Override
        public OperationLogContext setContext(OperationLogContext context) {
            return null;
        }
    }

    @FunctionalInterface
    interface ThrowingAction {
        Object run() throws Throwable;
    }

    private MethodInvocation simpleInvocation(Object target, Method method, Object[] args, ThrowingAction action) {
        return new MethodInvocation() {
            @Override
            public Method getMethod() {
                return method;
            }

            @Override
            public Object[] getArguments() {
                return args;
            }

            @Override
            public Object proceed() throws Throwable {
                return action.run();
            }

            @Override
            public Object getThis() {
                return target;
            }

            @Override
            public AccessibleObject getStaticPart() {
                return method;
            }
        };
    }

    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "DEFAULT", bizNo = "#id")
    @interface MyOpLog {
        @AliasFor(annotation = OperationLog.class, attribute = "bizTarget")
        String target();
    }

    static class SampleMetaTarget {
        public void plain() {}

        @MyOpLog(target = "META_TARGET")
        public String metaLogged(Long id) {
            return "ok-" + id;
        }

        @OperationLog(bizCategory = BizCategory.CREATE, bizTarget = "NULL_RES", bizNo = "#result.id", after = "#result")
        public Object returnsNull() {
            return null;
        }
    }

    @RequestMapping("//a///")
    static class MultiMethodController {
        @RequestMapping(path = "//b///", method = {RequestMethod.GET, RequestMethod.POST})
        public void doubleSlash() {}

        @RequestMapping(path = "/h", method = RequestMethod.HEAD)
        public void head() {}

        @RequestMapping(path = "/o", method = RequestMethod.OPTIONS)
        public void options() {}
    }

    static class SecretItem {
        @DiffKey
        final Long id;
        @DiffField(mask = MaskType.PASSWORD)
        final String password;
        @DiffIgnore
        final String ignoredSecret;

        SecretItem(Long id, String password, String ignoredSecret) {
            this.id = id;
            this.password = password;
            this.ignoredSecret = ignoredSecret;
        }
    }

    record SecretContainer(Map<String, SecretItem> map, List<SecretItem> items) {}
}
