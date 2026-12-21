package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.context.OperationLogDiffContext;
import io.github.dk900912.oplog.context.OperationLogSynchronizationManager;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.support.diff.ChangeType;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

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
    }
}
