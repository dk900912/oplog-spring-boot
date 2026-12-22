package io.github.dk900912.oplog.parser;

import org.apache.commons.lang3.ArrayUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.util.ClassUtils;
import org.springframework.util.CollectionUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static io.github.dk900912.oplog.constant.Constants.REQUEST_MAPPING_DELIMITER;

/**
 * Parsing {@link RequestMapping} annotation metadata with instance-level positive and negative caching.
 * Implements {@link EndpointResolver} as the default Spring Web endpoint resolution strategy.
 *
 * @author dukui
 */
public class RequestMappingParser implements Parser<Method>, EndpointResolver {

    private static final Logger logger = LoggerFactory.getLogger(RequestMappingParser.class);

    private static final boolean REQUEST_MAPPING_PRESENT = ClassUtils.isPresent(
            "org.springframework.web.bind.annotation.RequestMapping", RequestMappingParser.class.getClassLoader());

    private final ConcurrentHashMap<CacheKey, Optional<String>> cache = new ConcurrentHashMap<>(128);

    @Override
    @Nullable
    public String parse(Method target) {
        return parse(target, target.getDeclaringClass());
    }

    @Override
    @Nullable
    public String resolve(Method method, @Nullable Class<?> targetClass) {
        return parse(method, targetClass);
    }

    @Nullable
    public String parse(Method method, @Nullable Class<?> targetClass) {
        if (!REQUEST_MAPPING_PRESENT) {
            return null;
        }
        Class<?> userType = ClassUtils.getUserClass(targetClass != null ? targetClass : method.getDeclaringClass());
        return cache.computeIfAbsent(new CacheKey(userType, method), this::doParse).orElse(null);
    }

    private Optional<String> doParse(CacheKey key) {
        try {
            Method method = key.method();
            Class<?> userType = key.targetClass();
            Method specificMethod = AopUtils.getMostSpecificMethod(method, userType);

            RequestMapping methodMapping = AnnotatedElementUtils.findMergedAnnotation(specificMethod, RequestMapping.class);
            if (methodMapping == null && specificMethod != method) {
                methodMapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
            }
            if (methodMapping == null) {
                return Optional.empty();
            }

            RequestMapping classMapping = AnnotatedElementUtils.findMergedAnnotation(userType, RequestMapping.class);
            RequestMapping declaringClassMapping = userType != method.getDeclaringClass()
                    ? AnnotatedElementUtils.findMergedAnnotation(ClassUtils.getUserClass(method.getDeclaringClass()), RequestMapping.class)
                    : null;
            if (classMapping == null) {
                classMapping = declaringClassMapping;
            }

            List<String> segments = new ArrayList<>(8);
            appendFirstPath(segments, classMapping);
            appendFirstPath(segments, methodMapping);

            String path = CollectionUtils.isEmpty(segments)
                    ? REQUEST_MAPPING_DELIMITER
                    : segments.stream()
                            .filter(StringUtils::isNotEmpty)
                            .collect(Collectors.joining(REQUEST_MAPPING_DELIMITER, REQUEST_MAPPING_DELIMITER, ""));

            RequestMethod[] httpMethods = ArrayUtils.isNotEmpty(methodMapping.method())
                    ? methodMapping.method()
                    : (classMapping != null && ArrayUtils.isNotEmpty(classMapping.method())
                            ? classMapping.method()
                            : (declaringClassMapping != null ? declaringClassMapping.method() : null));
            if (ArrayUtils.isNotEmpty(httpMethods)) {
                String methodNames = Arrays.stream(httpMethods)
                        .map(RequestMethod::name)
                        .collect(Collectors.joining(","));
                return Optional.of(methodNames + " " + path);
            }
            return Optional.of(path);
        } catch (Exception ex) {
            logger.warn("Failed to parse @RequestMapping info for method '{}': {}", key.method().getName(), ex.getMessage());
        }
        return Optional.empty();
    }

    private void appendFirstPath(List<String> segments, @Nullable RequestMapping mapping) {
        if (mapping != null && ArrayUtils.isNotEmpty(mapping.path())) {
            String[] split = StringUtils.split(mapping.path()[0], REQUEST_MAPPING_DELIMITER);
            if (ArrayUtils.isNotEmpty(split)) {
                segments.addAll(Arrays.asList(split));
            }
        }
    }

    private record CacheKey(Class<?> targetClass, Method method) {}
}
