package io.github.dk900912.oplog.parser;

import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.model.OperationLogMetadata;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Parsing and caching {@link OperationLog} annotation metadata per {@code (targetClass, method)}.
 *
 * @author dukui
 */
public class OperationLogMetadataParser implements Parser<Method> {

    private final ConcurrentHashMap<CacheKey, Optional<OperationLogMetadata>> cache = new ConcurrentHashMap<>(128);

    @Override
    @Nullable
    public OperationLogMetadata parse(Method target) {
        return parse(target, target.getDeclaringClass());
    }

    @Nullable
    public OperationLogMetadata parse(Method method, @Nullable Class<?> targetClass) {
        Class<?> effectiveClass = targetClass != null ? targetClass : method.getDeclaringClass();
        return cache.computeIfAbsent(new CacheKey(effectiveClass, method), this::doParse).orElse(null);
    }

    private Optional<OperationLogMetadata> doParse(CacheKey key) {
        Method specificMethod = AopUtils.getMostSpecificMethod(key.method(), key.targetClass());
        OperationLog annotation = AnnotatedElementUtils.findMergedAnnotation(specificMethod, OperationLog.class);
        if (annotation == null && specificMethod != key.method()) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(key.method(), OperationLog.class);
        }
        if (annotation == null) {
            return Optional.empty();
        }
        Set<String> ignoreFields = annotation.ignoreFields().length == 0
                ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(annotation.ignoreFields())));
        return Optional.of(new OperationLogMetadata(
                annotation.bizCategory(),
                annotation.bizCategoryCode(),
                annotation.bizTarget(),
                annotation.bizNo(),
                annotation.before(),
                annotation.after(),
                ignoreFields
        ));
    }

    private record CacheKey(Class<?> targetClass, Method method) {}
}
