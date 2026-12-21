package io.github.dk900912.oplog.parser;

import io.github.dk900912.oplog.model.SpelEvaluationTarget;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class OperationLogSpelParserTest {

    @Test
    void shouldEvaluateBeanMethodResultAndLiteralSafely() throws Exception {
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("lookupService", new LookupService());

        OperationLogSpelParser parser = new OperationLogSpelParser();
        parser.setBeanFactory(beanFactory);

        Method method = SampleService.class.getDeclaredMethod("update", Long.class, String.class);
        MethodInvocation invocation = simpleInvocation(new SampleService(), method, new Object[]{42L, "new-vpc"});

        // Literal containing '#1' must not be parsed as SpEL
        String literal = parser.parseString(new SpelEvaluationTarget(invocation, null, "#1 order"));
        assertThat(literal).isEqualTo("#1 order");

        // Bean lookup with multiple arguments preserves native return type
        Object before = parser.parseExpression(invocation, null, false, "@lookupService.find(#id, #name)");
        assertThat(before).isEqualTo(new Snapshot(42L, "found:new-vpc"));

        // #result binding works for after expression
        Snapshot returned = new Snapshot(42L, "updated");
        Object after = parser.parseExpression(invocation, returned, true, "#result");
        assertThat(after).isSameAs(returned);
        assertThat(parser.referencesResult("#result.id")).isTrue();
    }

    private MethodInvocation simpleInvocation(Object target, Method method, Object[] args) {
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

    record Snapshot(Long id, String name) {}

    static class LookupService {
        public Snapshot find(Long id, String name) {
            return new Snapshot(id, "found:" + name);
        }
    }

    static class SampleService {
        public Snapshot update(Long id, String name) {
            return new Snapshot(id, name);
        }
    }
}
