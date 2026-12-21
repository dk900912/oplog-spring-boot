package io.github.dk900912.oplog.advisor.pointcut;

import io.github.dk900912.oplog.annotation.OperationLog;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.reflect.Method;

/**
 * {@link StaticMethodMatcherPointcut} matching methods (including composed meta-annotations
 * and implementation-class overrides behind JDK dynamic proxies) annotated with {@link OperationLog}.
 *
 * @author dukui
 */
public class OperationLogPointcut extends StaticMethodMatcherPointcut {
    @Override
    public boolean matches(Method method, Class<?> targetClass) {
        Method specificMethod = AopUtils.getMostSpecificMethod(method, targetClass);
        return AnnotatedElementUtils.hasAnnotation(specificMethod, OperationLog.class)
                || AnnotatedElementUtils.hasAnnotation(method, OperationLog.class);
    }
}
