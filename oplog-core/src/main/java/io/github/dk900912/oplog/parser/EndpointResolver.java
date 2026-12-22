package io.github.dk900912.oplog.parser;

import org.jspecify.annotations.Nullable;

import java.lang.reflect.Method;

/**
 * Strategy interface for resolving an endpoint identifier (such as an HTTP request
 * mapping or RPC route) for an intercepted method invocation.
 * <p>
 * Decouples operation log recording from Spring Web's {@code @RequestMapping} parsing
 * so non-web or custom-routed applications can supply their own resolver bean.
 *
 * @author dukui
 */
@FunctionalInterface
public interface EndpointResolver {

    /**
     * Resolve the endpoint identifier for the given method invocation.
     *
     * @param method the invoked method
     * @param targetClass the target class, or {@code null} to fall back to the method's declaring class
     * @return the resolved endpoint string, or {@code null} if not applicable
     */
    @Nullable
    String resolve(Method method, @Nullable Class<?> targetClass);
}
