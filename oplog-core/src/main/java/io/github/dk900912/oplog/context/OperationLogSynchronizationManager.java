package io.github.dk900912.oplog.context;

import io.github.dk900912.oplog.support.OperationLogOperations;
import org.springframework.util.ClassUtils;
import org.springframework.util.StringUtils;

import java.lang.reflect.Constructor;

import static io.github.dk900912.oplog.constant.Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY;
import static io.github.dk900912.oplog.constant.Constants.DEFAULT_CONTEXT_STRATEGY;

/**
 * The methods {@link #clear()} and {@link #register(OperationLogContext)}
 * should not be used except internally by {@link OperationLogOperations} implementations.
 *
 * @author dukui
 */
public class OperationLogSynchronizationManager {

    private static OperationLogContextStrategy strategy;

    static {
        initialize();
    }

    private OperationLogSynchronizationManager() {}

    private static void initialize() {
        String raw = System.getProperty(CONTEXT_STRATEGY_SYSTEM_PROPERTY);
        String strategyName = StringUtils.hasText(raw) ? raw.trim() : DEFAULT_CONTEXT_STRATEGY;

        if (DEFAULT_CONTEXT_STRATEGY.equals(strategyName)) {
            strategy = new ThreadLocalOperationLogContextStrategy();
        } else {
            try {
                ClassLoader cl = Thread.currentThread().getContextClassLoader();
                Class<?> clazz = ClassUtils.forName(strategyName, cl != null ? cl : OperationLogSynchronizationManager.class.getClassLoader());
                if (!OperationLogContextStrategy.class.isAssignableFrom(clazz)) {
                    throw new IllegalStateException(
                            "Context strategy class must implement OperationLogContextStrategy: " + strategyName);
                }
                Constructor<?> customStrategy = clazz.getConstructor();
                strategy = (OperationLogContextStrategy) customStrategy.newInstance();
            } catch (Exception ex) {
                throw new IllegalStateException(
                        "Failed to initialize OperationLogContextStrategy: " + strategyName, ex);
            }
        }
    }

    public static OperationLogContext getContext() {
        return strategy.getContext();
    }

    public static OperationLogContext register(OperationLogContext context) {
        return strategy.setContext(context);
    }

    public static OperationLogContext clear() {
        return strategy.clearContext();
    }
}
