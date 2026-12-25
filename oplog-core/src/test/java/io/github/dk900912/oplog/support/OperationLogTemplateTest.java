package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.context.OperationLogContextStrategy;
import io.github.dk900912.oplog.context.OperationLogDiffContext;
import io.github.dk900912.oplog.context.OperationLogSynchronizationManager;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.OperationLogInfo;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.service.LogRecordCustomizer;
import io.github.dk900912.oplog.diff.ChangeType;
import io.github.dk900912.oplog.diff.DiffSpec;
import io.github.dk900912.oplog.parser.EndpointResolver;
import io.github.dk900912.oplog.parser.OperationLogSpelParser;
import io.github.dk900912.oplog.parser.RequestMappingParser;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperationLogTemplateTest {

    @AfterEach
    void cleanupContext() {
        while (OperationLogSynchronizationManager.getContext() != null) {
            OperationLogSynchronizationManager.clear();
        }
    }

    @Test
    void shouldHandleThreeArgCallbackWithoutNpeAndCleanThreadLocal() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);

        SimpleOperationLogCallback<String, RuntimeException> callback =
                new SimpleOperationLogCallback<>(BizCategory.FIND, "VPC", "100") {
                    @Override
                    protected String doBizAction() {
                        return "ok";
                    }
                };

        String result = template.execute(callback);
        assertThat(result).isEqualTo("ok");
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getContentDiff()).isEmpty();
        assertThat(records.get(0).getBizNo()).isEqualTo("100");
    }

    @Test
    void shouldCleanContextOnPreProcessErrorAndNotMaskBusinessExceptionOnPersistenceFailure() {
        OperationLogTemplate template = new OperationLogTemplate("test");
        template.setOperatorService(() -> new Operator("u1", "Alice"));
        template.setLogRecordPersistenceService(record -> {
            throw new IllegalStateException("DB down");
        });

        // Pre-process error (missing @OperationLog annotation) must still unbind ThreadLocal
        MethodInvocation unannotated = invocation(new DemoService(), unannotatedMethod(), new Object[0], () -> "x");
        assertThatThrownBy(() -> template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(unannotated) {
            @Override
            public Object doWithOperationLog(io.github.dk900912.oplog.context.OperationLogContext context) {
                return null;
            }
        })).isInstanceOf(IllegalStateException.class);
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();

        // Persistence exception must not mask original business exception
        SimpleOperationLogCallback<String, IllegalArgumentException> failingCallback =
                SimpleOperationLogCallback.<String, IllegalArgumentException>builder()
                        .bizCategory(BizCategory.UPDATE)
                        .bizTarget("VPC")
                        .bizNo(1L)
                        .action(() -> {
                            throw new IllegalArgumentException("biz boom");
                        })
                        .build();

        assertThatThrownBy(() -> template.execute(failingCallback))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("biz boom");
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
    }

    @Test
    void shouldSkipAfterAndDiffWhenMethodFails() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);
        AtomicInteger afterCalls = new AtomicInteger();

        SimpleOperationLogCallback<String, RuntimeException> callback =
                SimpleOperationLogCallback.<String, RuntimeException>builder()
                        .bizCategory(BizCategory.UPDATE)
                        .bizTarget("VPC")
                        .bizNo(1L)
                        .before(() -> new VpcDto(1L, "old"))
                        .after(res -> {
                            afterCalls.incrementAndGet();
                            return new VpcDto(1L, "new");
                        })
                        .action(() -> {
                            throw new RuntimeException("update failed");
                        })
                        .build();

        assertThatThrownBy(() -> template.execute(callback))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("update failed");

        assertThat(afterCalls.get()).isZero();
        assertThat(records).hasSize(1);
        assertThat(records.get(0).isOperationResult()).isFalse();
        assertThat(records.get(0).getContentDiff()).isEmpty();
    }

    @Test
    void shouldSupportSpelBeforeAfterAndDeferredResultBizNoAndExplicitContextOverride() throws Throwable {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        bf.registerSingleton("vpcRepo", new VpcRepo());
        template.setBeanFactory(bf);

        // 1. SpEL @bean + #result
        Method updateMethod = DemoService.class.getDeclaredMethod("update", Long.class, String.class);
        MethodInvocation updateInv = invocation(new DemoService(), updateMethod, new Object[]{10L, "after-name"},
                () -> new VpcDto(10L, "after-name"));
        template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(updateInv) {
            @Override
            public Object doWithOperationLog(io.github.dk900912.oplog.context.OperationLogContext context) throws Throwable {
                return updateInv.proceed();
            }
        });

        assertThat(records).hasSize(1);
        assertThat(records.get(0).getBizNo()).isEqualTo("10");
        assertThat(records.get(0).getTenant()).isEqualTo("order-service");
        assertThat(records.get(0).getOperatorId()).isEqualTo("u1");
        assertThat(records.get(0).getOperatorName()).isEqualTo("Alice");
        assertThat(records.get(0).getOperationTime()).isNotNull();
        assertThat(records.get(0).getTargetExecutionTime()).isNotNull().isGreaterThanOrEqualTo(0L);
        assertThat(records.get(0).getContentDiff()).hasSize(1);
        assertThat(records.get(0).getContentDiff().get(0).before()).isEqualTo("before-name");
        assertThat(records.get(0).getContentDiff().get(0).after()).isEqualTo("after-name");
        assertThat(records.get(0).getContentDiffText()).contains("before-name").contains("after-name");

        // 2. CREATE with deferred #result.id bizNo
        Method createMethod = DemoService.class.getDeclaredMethod("create", String.class);
        MethodInvocation createInv = invocation(new DemoService(), createMethod, new Object[]{"created-vpc"},
                () -> new VpcDto(999L, "created-vpc"));
        template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(createInv) {
            @Override
            public Object doWithOperationLog(io.github.dk900912.oplog.context.OperationLogContext context) throws Throwable {
                return createInv.proceed();
            }
        });

        assertThat(records).hasSize(2);
        assertThat(records.get(1).getBizNo()).isEqualTo("999");
        assertThat(records.get(1).getContentDiff()).extracting(d -> d.changeType()).containsOnly(ChangeType.ADDED);

        // 3. Explicit OperationLogDiffContext overrides SpEL
        MethodInvocation overrideInv = invocation(new DemoService(), updateMethod, new Object[]{10L, "ctx-after"}, () -> {
            OperationLogDiffContext.putBefore(new VpcDto(10L, "ctx-before"));
            OperationLogDiffContext.putAfter(new VpcDto(10L, "ctx-after"));
            return new VpcDto(10L, "ignored-return");
        });
        template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(overrideInv) {
            @Override
            public Object doWithOperationLog(io.github.dk900912.oplog.context.OperationLogContext context) throws Throwable {
                return overrideInv.proceed();
            }
        });

        assertThat(records).hasSize(3);
        assertThat(records.get(2).getContentDiff()).hasSize(1);
        assertThat(records.get(2).getContentDiff().get(0).before()).isEqualTo("ctx-before");
        assertThat(records.get(2).getContentDiff().get(0).after()).isEqualTo("ctx-after");
    }

    @Test
    void shouldSupportCustomCallbackAndHandlerAndRespectOverrideOrder() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);

        record CustomCallback(String bizNo, VpcDto before, VpcDto after)
                implements OperationLogCallback<VpcDto, RuntimeException> {
            @Override
            public VpcDto doWithOperationLog(OperationLogContext context) {
                return after;
            }
        }

        OperationLogCallbackHandler customHandler = new OperationLogCallbackHandler() {
            @Override
            public boolean supports(OperationLogCallback<?, ?> callback) {
                return callback instanceof CustomCallback;
            }

            @Override
            public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
                CustomCallback custom = (CustomCallback) callback;
                return new OperationLogInfo(BizCategory.UPDATE, "CUSTOM", custom.bizNo(), null, DiffSpec.empty());
            }

            @Override
            public boolean hasBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
                return true;
            }

            @Override
            public Object resolveBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
                return ((CustomCallback) callback).before();
            }

            @Override
            public Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                        Object result, boolean succeeded) {
                return result;
            }
        };

        template.addCallbackHandler(customHandler);
        VpcDto result = template.execute(new CustomCallback(
                "c-1",
                new VpcDto(1L, "old-custom"),
                new VpcDto(1L, "new-custom")
        ));

        assertThat(result).isEqualTo(new VpcDto(1L, "new-custom"));
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getOperationTarget()).isEqualTo("CUSTOM");
        assertThat(records.get(0).getBizNo()).isEqualTo("c-1");
        assertThat(records.get(0).getContentDiff()).hasSize(1);
        assertThat(records.get(0).getContentDiff().get(0).before()).isEqualTo("old-custom");
        assertThat(records.get(0).getContentDiff().get(0).after()).isEqualTo("new-custom");

        // Clearing custom handlers restores only built-in defaults
        template.setCallbackHandlers(List.of());
        assertThatThrownBy(() -> template.execute(new CustomCallback(
                "c-2",
                new VpcDto(2L, "a"),
                new VpcDto(2L, "b")
        )))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unsupported OperationLogCallback");

        // Custom handler registered before built-ins can override built-in SimpleOperationLogCallback
        template.setCallbackHandlers(List.of(new OperationLogCallbackHandler() {
            @Override
            public boolean supports(OperationLogCallback<?, ?> callback) {
                return callback instanceof SimpleOperationLogCallback<?, ?>;
            }

            @Override
            public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
                return new OperationLogInfo(BizCategory.ADJUST_RESOURCE, "OVERRIDDEN", "override-1", null, DiffSpec.empty());
            }
        }));
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.FIND)
                .bizTarget("ORIGINAL")
                .bizNo("orig-1")
                .action(() -> "ok")
                .build());

        assertThat(records).hasSize(2);
        assertThat(records.get(1).getOperationCategory()).isEqualTo(BizCategory.ADJUST_RESOURCE);
        assertThat(records.get(1).getOperationTarget()).isEqualTo("OVERRIDDEN");
        assertThat(records.get(1).getBizNo()).isEqualTo("override-1");
    }

    @Test
    void shouldApplyLogRecordCustomizersInOrderAndIsolateFailures() {
        List<LogRecord> records = new ArrayList<>();
        List<String> order = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);

        LogRecordCustomizer first = (record, ctx) -> {
            order.add("first");
            record.putExtension("traceId", "trace-123");
            record.setOperatorIp("192.168.1.99");
        };
        LogRecordCustomizer failing = (record, ctx) -> {
            order.add("failing");
            throw new RuntimeException("customizer boom");
        };
        LogRecordCustomizer third = (record, ctx) -> {
            order.add("third");
            record.putExtension("step", order.size());
        };

        template.setLogRecordCustomizers(List.of(first, failing));
        template.addLogRecordCustomizer(third);

        String result = template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo("42")
                .action(() -> "ok")
                .build());

        assertThat(result).isEqualTo("ok");
        assertThat(order).containsExactly("first", "failing", "third");
        assertThat(records).hasSize(1);
        LogRecord record = records.get(0);
        assertThat(record.getOperatorIp()).isEqualTo("192.168.1.99");
        assertThat(record.getExtensions())
                .containsEntry("traceId", "trace-123")
                .containsEntry("step", 3);
    }

    @Test
    void shouldPropagateOperatorIpAndPopulateErrorMessage() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = new OperationLogTemplate("order-service");
        template.setOperatorService(() -> new Operator("u1", "Alice", "10.0.0.8"));
        template.setLogRecordPersistenceService(records::add);

        // Success case: operatorIp propagated, errorMessage is null
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.FIND)
                .bizTarget("VPC")
                .bizNo("1")
                .action(() -> "ok")
                .build());

        // Exception with message
        assertThatThrownBy(() -> template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo("2")
                .action(() -> {
                    throw new IllegalStateException("quota exceeded");
                })
                .build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("quota exceeded");

        // Exception with null message -> fallback to simple class name
        assertThatThrownBy(() -> template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.DELETE)
                .bizTarget("VPC")
                .bizNo("3")
                .action(() -> {
                    throw new IllegalArgumentException((String) null);
                })
                .build()))
                .isInstanceOf(IllegalArgumentException.class);

        // Exception with blank message -> fallback to simple class name
        assertThatThrownBy(() -> template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.DELETE)
                .bizTarget("VPC")
                .bizNo("4")
                .action(() -> {
                    throw new UnsupportedOperationException("   ");
                })
                .build()))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThat(records).hasSize(4);
        assertThat(records.get(0).getOperatorIp()).isEqualTo("10.0.0.8");
        assertThat(records.get(0).getErrorMessage()).isNull();

        assertThat(records.get(1).getOperatorIp()).isEqualTo("10.0.0.8");
        assertThat(records.get(1).getErrorMessage()).isEqualTo("quota exceeded");

        assertThat(records.get(2).getErrorMessage()).isEqualTo("IllegalArgumentException");
        assertThat(records.get(3).getErrorMessage()).isEqualTo("UnsupportedOperationException");
    }

    @Test
    void shouldDelegateBindingToCustomContextStrategy() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);

        List<String> strategyCalls = new ArrayList<>();
        ThreadLocal<OperationLogContext> holder = new ThreadLocal<>();
        OperationLogContextStrategy customStrategy = new OperationLogContextStrategy() {
            @Override
            public OperationLogContext clearContext() {
                strategyCalls.add("clear");
                OperationLogContext prev = holder.get();
                if (prev != null && prev.getParent() != null) {
                    holder.set(prev.getParent());
                } else {
                    holder.remove();
                }
                return prev;
            }

            @Override
            public OperationLogContext getContext() {
                strategyCalls.add("get");
                return holder.get();
            }

            @Override
            public OperationLogContext setContext(OperationLogContext context) {
                strategyCalls.add("set");
                OperationLogContext prev = holder.get();
                holder.set(context);
                return prev;
            }
        };

        template.setContextStrategy(customStrategy);

        String result = template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.CREATE)
                .bizTarget("VPC")
                .bizNo("9")
                .action(() -> {
                    assertThat(holder.get()).isNotNull();
                    assertThat(OperationLogSynchronizationManager.hasActiveStrategy()).isTrue();
                    assertThat(OperationLogSynchronizationManager.getContext()).isSameAs(holder.get());
                    return "created";
                })
                .build());

        assertThat(result).isEqualTo("created");
        assertThat(holder.get()).isNull();
        assertThat(OperationLogSynchronizationManager.hasActiveStrategy()).isFalse();
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
        assertThat(strategyCalls).containsExactly("get", "set", "get", "clear");
        assertThat(records).hasSize(1);
    }

    @Test
    void shouldRouteDiffContextToCustomStrategyIncludingNestedCallsAndCleanUp() {
        List<LogRecord> defaultRecords = new ArrayList<>();
        List<LogRecord> customARecords = new ArrayList<>();
        List<LogRecord> customBRecords = new ArrayList<>();

        OperationLogTemplate defaultTemplate = newTemplate(defaultRecords);

        // Intentionally naive non-stacking strategy to prove nesting with default template never clobbers it
        ThreadLocal<OperationLogContext> holderA = new ThreadLocal<>();
        OperationLogContextStrategy strategyA = naiveStrategy(holderA);
        OperationLogTemplate templateA = newTemplate(customARecords);
        templateA.setContextStrategy(strategyA);

        ThreadLocal<OperationLogContext> holderB = new ThreadLocal<>();
        OperationLogContextStrategy strategyB = naiveStrategy(holderB);
        OperationLogTemplate templateB = newTemplate(customBRecords);
        templateB.setContextStrategy(strategyB);

        // 1. Single custom strategy with putBefore / putAfter / putDiff
        templateA.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("A_SINGLE")
                .bizNo("a-1")
                .action(() -> {
                    OperationLogDiffContext.putBefore(new VpcDto(1L, "old-a"));
                    OperationLogDiffContext.putAfter(new VpcDto(1L, "new-a"));
                    return "ok";
                })
                .build());

        // 2. Outer=default -> Inner=customA (putDiff inside A must not leak into default)
        defaultTemplate.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("D_OUTER")
                .bizNo("d-outer")
                .action(() -> {
                    OperationLogDiffContext.putBefore(new VpcDto(2L, "d-old"));
                    templateA.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                            .bizCategory(BizCategory.UPDATE)
                            .bizTarget("A_INNER")
                            .bizNo("a-inner")
                            .action(() -> {
                                OperationLogDiffContext.putDiff(
                                        new VpcDto(2L, "a-inner-old"),
                                        new VpcDto(2L, "a-inner-new"));
                                return "ok";
                            })
                            .build());
                    OperationLogDiffContext.putAfter(new VpcDto(2L, "d-new"));
                    return "ok";
                })
                .build());

        // 3. Outer=customA -> Middle=default -> Inner=customB -> exception unwinds cleanly
        assertThatThrownBy(() -> templateA.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("A_OUTER")
                .bizNo("a-outer")
                .action(() -> {
                    OperationLogDiffContext.putBefore(new VpcDto(3L, "a-outer-old"));
                    defaultTemplate.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                            .bizCategory(BizCategory.UPDATE)
                            .bizTarget("D_MID")
                            .bizNo("d-mid")
                            .action(() -> {
                                OperationLogDiffContext.putDiff(
                                        new VpcDto(3L, "d-mid-old"),
                                        new VpcDto(3L, "d-mid-new"));
                                assertThatThrownBy(() -> templateB.execute(
                                        SimpleOperationLogCallback.<String, RuntimeException>builder()
                                                .bizCategory(BizCategory.UPDATE)
                                                .bizTarget("B_INNER")
                                                .bizNo("b-inner")
                                                .action(() -> {
                                                    OperationLogDiffContext.putDiff(
                                                            new VpcDto(3L, "b-old"),
                                                            new VpcDto(3L, "b-new"));
                                                    throw new IllegalStateException("inner boom");
                                                })
                                                .build()))
                                        .isInstanceOf(IllegalStateException.class)
                                        .hasMessage("inner boom");
                                assertThat(holderB.get()).isNull();
                                return "ok";
                            })
                            .build());
                    assertThat(holderA.get()).isNotNull();
                    OperationLogDiffContext.putAfter(new VpcDto(3L, "a-outer-new"));
                    throw new RuntimeException("outer boom");
                })
                .build()))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("outer boom");

        assertThat(holderA.get()).isNull();
        assertThat(holderB.get()).isNull();
        assertThat(OperationLogSynchronizationManager.hasActiveStrategy()).isFalse();
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();

        assertThat(customARecords).hasSize(3);
        assertThat(customARecords.get(0).getContentDiff().get(0).before()).isEqualTo("old-a");
        assertThat(customARecords.get(0).getContentDiff().get(0).after()).isEqualTo("new-a");
        assertThat(customARecords.get(1).getContentDiff().get(0).before()).isEqualTo("a-inner-old");
        assertThat(customARecords.get(1).getContentDiff().get(0).after()).isEqualTo("a-inner-new");
        // outer boom failed with diffOnFailure=false -> no diff computed, but snapshots captured on A
        assertThat(customARecords.get(2).getPreviousContent()).isEqualTo(new VpcDto(3L, "a-outer-old"));
        assertThat(customARecords.get(2).getCurrentContent()).isEqualTo(new VpcDto(3L, "a-outer-new"));

        assertThat(defaultRecords).hasSize(2);
        // Inner default ran first inside outer A
        assertThat(defaultRecords.get(0).getBizNo()).isEqualTo("d-outer");
        assertThat(defaultRecords.get(0).getContentDiff().get(0).before()).isEqualTo("d-old");
        assertThat(defaultRecords.get(0).getContentDiff().get(0).after()).isEqualTo("d-new");
        assertThat(defaultRecords.get(1).getBizNo()).isEqualTo("d-mid");
        assertThat(defaultRecords.get(1).getContentDiff().get(0).before()).isEqualTo("d-mid-old");
        assertThat(defaultRecords.get(1).getContentDiff().get(0).after()).isEqualTo("d-mid-new");

        assertThat(customBRecords).hasSize(1);
        assertThat(customBRecords.get(0).getPreviousContent()).isEqualTo(new VpcDto(3L, "b-old"));
        assertThat(customBRecords.get(0).getCurrentContent()).isEqualTo(new VpcDto(3L, "b-new"));
    }

    @Test
    void shouldPreserveBeanFactoryWhenReplacingSpelParser() throws Throwable {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        bf.registerSingleton("vpcRepo", new VpcRepo());
        template.setBeanFactory(bf);

        // Replace parser AFTER setBeanFactory — @vpcRepo must still resolve
        template.setSpelParser(new OperationLogSpelParser());

        Method updateMethod = DemoService.class.getDeclaredMethod("update", Long.class, String.class);
        MethodInvocation updateInv = invocation(new DemoService(), updateMethod, new Object[]{10L, "after-name"},
                () -> new VpcDto(10L, "after-name"));
        template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(updateInv) {
            @Override
            public Object doWithOperationLog(OperationLogContext context) throws Throwable {
                return updateInv.proceed();
            }
        });

        assertThat(records).hasSize(1);
        assertThat(records.get(0).getContentDiff()).hasSize(1);
        assertThat(records.get(0).getContentDiff().get(0).before()).isEqualTo("before-name");
        assertThat(records.get(0).getContentDiff().get(0).after()).isEqualTo("after-name");
    }

    @Test
    void shouldRethrowFatalErrorWhenBusinessSucceededAndSuppressWhenBusinessFailed() {
        // 1. Business succeeded + persist throws Error -> Error is rethrown
        OperationLogTemplate template = new OperationLogTemplate("err-test");
        template.setOperatorService(() -> new Operator("u1", "Alice"));
        AssertionError persistError = new AssertionError("fatal persist error");
        template.setLogRecordPersistenceService(record -> {
            throw persistError;
        });

        assertThatThrownBy(() -> template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo("1")
                .action(() -> "ok")
                .build()))
                .isSameAs(persistError);
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();

        // 2. Business threw Exception + persist throws Error -> business Exception kept, Error suppressed
        IllegalStateException bizEx = new IllegalStateException("biz failure");
        assertThatThrownBy(() -> template.execute(SimpleOperationLogCallback.<String, IllegalStateException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo("2")
                .action(() -> {
                    throw bizEx;
                })
                .build()))
                .isSameAs(bizEx)
                .satisfies(thrown -> assertThat(thrown.getSuppressed()).containsExactly(persistError));

        // 3. Business threw the SAME Error instance as persist -> no Self-suppression IllegalArgumentException
        AtomicReference<Error> sharedRef = new AtomicReference<>();
        AssertionError sharedError = new AssertionError("shared error");
        sharedRef.set(sharedError);
        template.setLogRecordPersistenceService(record -> {
            throw sharedRef.get();
        });
        assertThatThrownBy(() -> template.execute(SimpleOperationLogCallback.<String, Error>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo("3")
                .action(() -> {
                    throw sharedError;
                })
                .build()))
                .isSameAs(sharedError)
                .satisfies(thrown -> assertThat(thrown.getSuppressed()).isEmpty());
    }

    private OperationLogContextStrategy naiveStrategy(ThreadLocal<OperationLogContext> holder) {
        return new OperationLogContextStrategy() {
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
    }

    @Test
    void shouldUseCustomEndpointResolverAndPropagateBizCategoryCode() throws Throwable {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = newTemplate(records);
        assertThatThrownBy(() -> template.setEndpointResolver(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> template.setRequestMappingParser(null))
                .isInstanceOf(NullPointerException.class);

        EndpointResolver customResolver = (method, targetClass) ->
                "RPC " + (targetClass == null ? method.getDeclaringClass().getSimpleName() : targetClass.getSimpleName())
                        + "#" + method.getName();
        template.setEndpointResolver(customResolver);

        // 1. Declarative @OperationLog(bizCategoryCode = "APPROVE") with default BizCategory.CUSTOM
        Method approveMethod = DemoService.class.getDeclaredMethod("approve", String.class);
        MethodInvocation approveInv = invocation(new DemoService(), approveMethod, new Object[]{"ord-7"}, () -> "approved");
        template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(approveInv) {
            @Override
            public Object doWithOperationLog(OperationLogContext context) throws Throwable {
                return approveInv.proceed();
            }
        });

        // 2. Programmatic SimpleOperationLogCallback with bizCategoryCode only -> defaults to BizCategory.CUSTOM
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategoryCode("DEPLOY")
                .bizTarget("SERVICE")
                .bizNo("svc-1")
                .action(() -> "deployed")
                .build());

        // 3. Programmatic with both explicit bizCategory and padded bizCategoryCode -> preserves category, trims code
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizCategoryCode("  ROLLBACK  ")
                .bizTarget("SERVICE")
                .bizNo("svc-2")
                .action(() -> "rolled-back")
                .build());

        // 4. Programmatic without bizCategoryCode -> falls back to bizCategory.name()
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.DELETE)
                .bizTarget("SERVICE")
                .bizNo("svc-3")
                .action(() -> "deleted")
                .build());

        // 5. setRequestMappingParser delegates to setEndpointResolver
        template.setRequestMappingParser(new RequestMappingParser());
        template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(approveInv) {
            @Override
            public Object doWithOperationLog(OperationLogContext context) throws Throwable {
                return approveInv.proceed();
            }
        });

        assertThat(records).hasSize(5);

        LogRecord approveRecord = records.get(0);
        assertThat(approveRecord.getRequestMapping()).isEqualTo("RPC DemoService#approve");
        assertThat(approveRecord.getOperationCategory()).isEqualTo(BizCategory.CUSTOM);
        assertThat(approveRecord.getOperationCategoryCode()).isEqualTo("APPROVE");
        assertThat(approveRecord.effectiveCategoryCode()).isEqualTo("APPROVE");

        LogRecord deployRecord = records.get(1);
        assertThat(deployRecord.getOperationCategory()).isEqualTo(BizCategory.CUSTOM);
        assertThat(deployRecord.getOperationCategoryCode()).isEqualTo("DEPLOY");
        assertThat(deployRecord.effectiveCategoryCode()).isEqualTo("DEPLOY");

        LogRecord rollbackRecord = records.get(2);
        assertThat(rollbackRecord.getOperationCategory()).isEqualTo(BizCategory.UPDATE);
        assertThat(rollbackRecord.getOperationCategoryCode()).isEqualTo("ROLLBACK");
        assertThat(rollbackRecord.effectiveCategoryCode()).isEqualTo("ROLLBACK");

        LogRecord deleteRecord = records.get(3);
        assertThat(deleteRecord.getOperationCategory()).isEqualTo(BizCategory.DELETE);
        assertThat(deleteRecord.getOperationCategoryCode()).isEqualTo("DELETE");
        assertThat(deleteRecord.effectiveCategoryCode()).isEqualTo("DELETE");

        assertThat(records.get(4).getRequestMapping()).isNull();
    }

    private OperationLogTemplate newTemplate(List<LogRecord> sink) {
        OperationLogTemplate template = new OperationLogTemplate("order-service");
        template.setOperatorService(() -> new Operator("u1", "Alice"));
        template.setLogRecordPersistenceService(sink::add);
        return template;
    }

    private Method unannotatedMethod() {
        try {
            return DemoService.class.getDeclaredMethod("plain");
        } catch (NoSuchMethodException ex) {
            throw new AssertionError(ex);
        }
    }

    @FunctionalInterface
    interface SupplierWithThrowable {
        Object get() throws Throwable;
    }

    private MethodInvocation invocation(Object target, Method method, Object[] args, SupplierWithThrowable action) {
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
                return action.get();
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

    record VpcDto(Long id, String name) {}

    static class VpcRepo {
        public VpcDto findById(Long id) {
            return new VpcDto(id, "before-name");
        }
    }

    static class DemoService {
        public String plain() {
            return "plain";
        }

        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepo.findById(#id)",
                after = "#result"
        )
        public VpcDto update(Long id, String name) {
            return new VpcDto(id, name);
        }

        @OperationLog(
                bizCategory = BizCategory.CREATE,
                bizTarget = "VPC",
                bizNo = "#result.id",
                after = "#result"
        )
        public VpcDto create(String name) {
            return new VpcDto(999L, name);
        }

        @OperationLog(
                bizCategoryCode = "APPROVE",
                bizTarget = "ORDER",
                bizNo = "#orderId"
        )
        public String approve(String orderId) {
            return "approved";
        }
    }
}
