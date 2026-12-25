package io.github.dk900912.oplog.parser;

import io.github.dk900912.oplog.model.SpelEvaluationTarget;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

class OperationLogSpelParserEdgeCasesTest {

    @Test
    void shouldHandleInvalidSyntaxMissingBeanNullValuesAndTypeReference() throws Exception {
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        OperationLogSpelParser parser = new OperationLogSpelParser();
        parser.setBeanFactory(bf);

        Method method = TargetBean.class.getDeclaredMethod("exec", Long.class, String.class);
        MethodInvocation inv = invocation(new TargetBean(), method, new Object[]{null, "abc"});

        assertThat(parser.parseExpression(inv, null, false, "#unclosed(")).isNull();
        assertThat(parser.parseExpression(inv, null, false, "@noSuchBean.call(#id)")).isNull();
        assertThat(parser.parseExpression(inv, null, true, "#result")).isNull();
        assertThat(parser.parseExpression(inv, null, true, "#result.id")).isNull();
        assertThat(parser.parseExpression(inv, null, true, "#result == null ? 'EMPTY' : #result")).isEqualTo("EMPTY");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv, null, "T(java.lang.Math).max(3, 7)"))).isEqualTo("7");
        assertThat(parser.parse(new SpelEvaluationTarget(inv, null, "T(java.lang.Math).max(3, 7)"))).isEqualTo(7);
        assertThat(parser.parseExpression(inv, null, false, "   ")).isNull();

        // Word-boundary check on referencesResult
        assertThat(parser.referencesResult("#result")).isTrue();
        assertThat(parser.referencesResult("#result.id")).isTrue();
        assertThat(parser.referencesResult("#resultId")).isFalse();
        assertThat(parser.referencesResult("#resultCount")).isFalse();
        assertThat(parser.referencesResult("#results")).isFalse();
        assertThat(parser.referencesResult("'#result'")).isFalse();
        assertThat(parser.referencesResult("'prefix #result'")).isFalse();
        assertThat(parser.referencesResult("'id=' + #result.id")).isTrue();

        // Literals containing #, @, or T( must NOT be misclassified as SpEL
        MethodInvocation inv1 = invocation(new TargetBean(), method, new Object[]{1L, "first"});
        MethodInvocation inv2 = invocation(new TargetBean(), method, new Object[]{2L, "second"});
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "order-123"))).isEqualTo("order-123");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "#100 item"))).isEqualTo("#100 item");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "foo#bar"))).isEqualTo("foo#bar");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "user@example.com"))).isEqualTo("user@example.com");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "'#literal'"))).isEqualTo("'#literal'");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "'hello #world'"))).isEqualTo("'hello #world'");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "update #user"))).isEqualTo("update #user");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "call @service"))).isEqualTo("call @service");

        // Expression cache reuse with different arguments
        assertThat(parser.parseString(new SpelEvaluationTarget(inv1, null, "#id + ':' + #name"))).isEqualTo("1:first");
        assertThat(parser.parseString(new SpelEvaluationTarget(inv2, null, "#id + ':' + #name"))).isEqualTo("2:second");

        // Clearing BeanFactory disables bean lookup safely
        parser.setBeanFactory(null);
        assertThat(parser.parseExpression(inv1, null, false, "@anyBean.run()")).isNull();
    }

    @Test
    void shouldHandleConcurrentSetBeanFactoryAndParseExpressionSafely() throws Exception {
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        bf.registerSingleton("echoBean", new EchoBean());

        OperationLogSpelParser parser = new OperationLogSpelParser();
        parser.setBeanFactory(bf);

        Method method = TargetBean.class.getDeclaredMethod("exec", Long.class, String.class);
        MethodInvocation inv = invocation(new TargetBean(), method, new Object[]{1L, "test"});

        int readers = 4;
        int iterationsPerReader = 200;
        CountDownLatch startGate = new CountDownLatch(1);
        AtomicBoolean keepToggling = new AtomicBoolean(true);
        ConcurrentLinkedQueue<Throwable> failures = new ConcurrentLinkedQueue<>();

        ExecutorService executor = Executors.newFixedThreadPool(readers + 1);
        try {
            Future<?> writer = executor.submit(() -> {
                try {
                    startGate.await();
                    boolean enabled = false;
                    while (keepToggling.get()) {
                        parser.setBeanFactory(enabled ? bf : null);
                        enabled = !enabled;
                    }
                } catch (Throwable ex) {
                    failures.add(ex);
                }
            });

            List<Future<?>> readerFutures = new ArrayList<>();
            for (int r = 0; r < readers; r++) {
                readerFutures.add(executor.submit(() -> {
                    try {
                        startGate.await();
                        for (int i = 0; i < iterationsPerReader; i++) {
                            Object beanResult = parser.parseExpression(inv, null, false, "@echoBean.echo(#name)");
                            if (beanResult != null && !"echo:test".equals(beanResult)) {
                                failures.add(new AssertionError("Unexpected bean evaluation result: " + beanResult));
                            }
                            Object paramResult = parser.parseExpression(inv, null, false, "#id + ':' + #name");
                            if (!"1:test".equals(paramResult)) {
                                failures.add(new AssertionError("Unexpected param evaluation result: " + paramResult));
                            }
                        }
                    } catch (Throwable ex) {
                        failures.add(ex);
                    }
                }));
            }

            startGate.countDown();
            for (Future<?> reader : readerFutures) {
                reader.get(15, TimeUnit.SECONDS);
            }
            keepToggling.set(false);
            writer.get(15, TimeUnit.SECONDS);
        } finally {
            keepToggling.set(false);
            executor.shutdownNow();
        }

        assertThat(failures).isEmpty();

        parser.setBeanFactory(bf);
        assertThat(parser.parseExpression(inv, null, false, "@echoBean.echo(#name)")).isEqualTo("echo:test");
        parser.setBeanFactory(null);
        assertThat(parser.parseExpression(inv, null, false, "@echoBean.echo(#name)")).isNull();
    }

    private MethodInvocation invocation(Object target, Method method, Object[] args) {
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
            public Object proceed() {
                return null;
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

    static class TargetBean {
        public void exec(Long id, String name) {}
    }

    static class EchoBean {
        public String echo(String value) {
            return "echo:" + value;
        }
    }
}
