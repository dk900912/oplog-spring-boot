package io.github.dk900912.oplog.parser;

import io.github.dk900912.oplog.model.SpelEvaluationTarget;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;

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
}
