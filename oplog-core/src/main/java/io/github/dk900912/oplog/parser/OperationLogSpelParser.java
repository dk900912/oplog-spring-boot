package io.github.dk900912.oplog.parser;

import io.github.dk900912.oplog.model.SpelEvaluationTarget;
import org.aopalliance.intercept.MethodInvocation;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.context.expression.BeanFactoryResolver;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.expression.EvaluationException;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.ParseException;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;

import static io.github.dk900912.oplog.constant.Constants.RESULT_VARIABLE;

/**
 * Thread-safe SpEL evaluator supporting method parameters, {@code #result}, and Spring bean lookup ({@code @bean.method(...)}).
 *
 * @author dukui
 */
public class OperationLogSpelParser implements Parser<SpelEvaluationTarget> {

    private static final Logger logger = LoggerFactory.getLogger(OperationLogSpelParser.class);

    private static final ParameterNameDiscoverer PARAMETER_NAME_DISCOVERER =
            new DefaultParameterNameDiscoverer();

    private final ExpressionParser expressionParser = new SpelExpressionParser();

    private final ConcurrentHashMap<String, Expression> expressionCache = new ConcurrentHashMap<>(128);

    private volatile @Nullable BeanFactoryResolver beanFactoryResolver;

    public void setBeanFactory(@Nullable BeanFactory beanFactory) {
        this.beanFactoryResolver = beanFactory == null ? null : new BeanFactoryResolver(beanFactory);
    }

    @Override
    @Nullable
    public Object parse(SpelEvaluationTarget target) {
        String expr = target.getOriginParsableTarget();
        if (!shouldParse(expr)) {
            return expr;
        }
        return evaluate(target, expr, Object.class, false);
    }

    @Nullable
    public String parseString(SpelEvaluationTarget target) {
        String expr = target.getOriginParsableTarget();
        if (!shouldParse(expr)) {
            return expr;
        }
        Object value = evaluate(target, expr, Object.class, false);
        return value == null ? null : String.valueOf(value);
    }

    /**
     * Evaluates a snapshot expression ({@code before} / {@code after}) strictly as SpEL, preserving the original object type.
     */
    @Nullable
    public Object parseExpression(MethodInvocation invocation,
                                  @Nullable Object result,
                                  boolean hasResult,
                                  String expression) {
        if (StringUtils.isBlank(expression)) {
            return null;
        }
        SpelEvaluationTarget info = new SpelEvaluationTarget(invocation, result, expression);
        return evaluate(info, expression, Object.class, hasResult);
    }

    public boolean referencesResult(@Nullable String expression) {
        return containsSpelToken(expression, true);
    }

    private <T> T evaluate(SpelEvaluationTarget info, String expr, Class<T> targetType, boolean bindNullResult) {
        MethodInvocation invocation = info.getMethodInvocation();
        Method method = invocation.getMethod();
        Object[] arguments = invocation.getArguments();
        Object rootObject = invocation.getThis();

        MethodBasedEvaluationContext context =
                new MethodBasedEvaluationContext(rootObject, method, arguments, PARAMETER_NAME_DISCOVERER);
        BeanFactoryResolver resolver = this.beanFactoryResolver;
        if (resolver != null) {
            context.setBeanResolver(resolver);
        }
        if (bindNullResult || info.getResult() != null) {
            context.setVariable(RESULT_VARIABLE, info.getResult());
        }

        try {
            Expression parsed = expressionCache.computeIfAbsent(expr, expressionParser::parseExpression);
            return parsed.getValue(context, targetType);
        } catch (ParseException | EvaluationException ex) {
            logger.warn("Failed to evaluate SpEL expression '{}' on method '{}': {}",
                    expr, method.getName(), ex.getMessage(), ex);
            return null;
        }
    }

    private boolean shouldParse(@Nullable String expression) {
        return containsSpelToken(expression, false);
    }

    /**
     * Quote-aware scanner that avoids misclassifying plain prose ("update #user", "call @service",
     * "user@example.com", "foo#bar") or quoted literals ("'hello #world'", "'prefix #result'") as SpEL.
     */
    private boolean containsSpelToken(@Nullable String expression, boolean resultOnly) {
        if (StringUtils.isEmpty(expression)) {
            return false;
        }
        int len = expression.length();
        char quote = 0;
        boolean afterDelimiter = true; // true at start of expression or after a SpEL operator/delimiter

        for (int i = 0; i < len; i++) {
            char c = expression.charAt(i);
            if (quote != 0) {
                if (c == '\\' && i + 1 < len) {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                    afterDelimiter = false;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
                afterDelimiter = false;
                continue;
            }
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (afterDelimiter) {
                if (c == '#' && i + 1 < len && isIdentStart(expression.charAt(i + 1))) {
                    if (!resultOnly || isResultVariable(expression, i + 1)) {
                        return true;
                    }
                } else if (!resultOnly && c == '@' && i + 1 < len && isIdentStart(expression.charAt(i + 1))) {
                    return true;
                } else if (!resultOnly && c == 'T' && i + 2 < len && expression.charAt(i + 1) == '('
                        && isIdentStart(expression.charAt(i + 2))) {
                    return true;
                }
            }
            afterDelimiter = isSpelDelimiter(c);
        }
        return false;
    }

    private boolean isResultVariable(String expr, int start) {
        int end = start + RESULT_VARIABLE.length();
        if (end > expr.length() || !expr.regionMatches(start, RESULT_VARIABLE, 0, RESULT_VARIABLE.length())) {
            return false;
        }
        return end == expr.length() || !isIdentPart(expr.charAt(end));
    }

    private boolean isIdentStart(char c) {
        return Character.isLetter(c) || c == '_';
    }

    private boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private boolean isSpelDelimiter(char c) {
        return switch (c) {
            case '(', '[', '{', ',', ':', '?', '+', '-', '*', '/', '%', '!', '=', '<', '>', '&', '|', ';' -> true;
            default -> false;
        };
    }
}
