package io.github.dk900912.oplog.context;

import org.springframework.util.ClassUtils;
import org.springframework.util.StringUtils;

import java.lang.reflect.Constructor;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

import static io.github.dk900912.oplog.constant.Constants.CONTEXT_STRATEGY_SYSTEM_PROPERTY;
import static io.github.dk900912.oplog.constant.Constants.DEFAULT_CONTEXT_STRATEGY;

/**
 * Central access point for the active {@link OperationLogContext} and {@link OperationLogContextStrategy}.
 * <p>
 * Maintains a thread-scoped stack of active strategies pushed via {@link #pushStrategy(OperationLogContextStrategy)}
 * so helpers such as {@link OperationLogDiffContext} automatically observe custom strategies configured on a
 * specific template instance. The stack itself is thread-local; cross-thread propagation (for example via
 * {@code InheritableThreadLocal} or {@code TransmittableThreadLocal}) still requires configuring the strategy
 * globally through {@code -Dspring.oplog.context.strategy=...}.
 * <p>
 * The methods {@link #clear()}, {@link #register(OperationLogContext)}, {@link #pushStrategy(OperationLogContextStrategy)},
 * and {@link #popStrategy()} should not be used except internally by
 * {@link io.github.dk900912.oplog.support.OperationLogOperations} implementations.
 *
 * @author dukui
 */
public class OperationLogSynchronizationManager {

    private static OperationLogContextStrategy strategy;

    private static final ThreadLocal<Deque<OperationLogContextStrategy>> ACTIVE_STRATEGIES = new ThreadLocal<>();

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

    /**
     * Push a thread-scoped active {@link OperationLogContextStrategy} onto the current thread's stack.
     * Every call must be paired with {@link #popStrategy()} in a {@code finally} block.
     *
     * @param activeStrategy the strategy to activate for the current thread (must not be {@code null})
     */
    public static void pushStrategy(OperationLogContextStrategy activeStrategy) {
        Objects.requireNonNull(activeStrategy, "activeStrategy must not be null");
        Deque<OperationLogContextStrategy> stack = ACTIVE_STRATEGIES.get();
        if (stack == null) {
            stack = new ArrayDeque<>();
            ACTIVE_STRATEGIES.set(stack);
        }
        stack.push(activeStrategy);
    }

    /**
     * Pop the most recently pushed active {@link OperationLogContextStrategy} from the current thread's stack.
     * Removes the backing {@link ThreadLocal} entry when the stack becomes empty to prevent thread-pool leaks.
     */
    public static void popStrategy() {
        Deque<OperationLogContextStrategy> stack = ACTIVE_STRATEGIES.get();
        if (stack == null) {
            return;
        }
        stack.poll();
        if (stack.isEmpty()) {
            ACTIVE_STRATEGIES.remove();
        }
    }

    /**
     * Return whether the current thread currently has an active strategy pushed onto its stack.
     *
     * @return {@code true} if at least one strategy is active on the current thread
     */
    public static boolean hasActiveStrategy() {
        Deque<OperationLogContextStrategy> stack = ACTIVE_STRATEGIES.get();
        return stack != null && !stack.isEmpty();
    }

    /**
     * Return the globally configured default {@link OperationLogContextStrategy}.
     *
     * @return the default strategy initialized from {@code spring.oplog.context.strategy}
     */
    public static OperationLogContextStrategy getDefaultStrategy() {
        return strategy;
    }

    private static OperationLogContextStrategy currentStrategy() {
        Deque<OperationLogContextStrategy> stack = ACTIVE_STRATEGIES.get();
        if (stack != null && !stack.isEmpty()) {
            return stack.peek();
        }
        return strategy;
    }

    public static OperationLogContext getContext() {
        return currentStrategy().getContext();
    }

    public static OperationLogContext register(OperationLogContext context) {
        return currentStrategy().setContext(context);
    }

    public static OperationLogContext clear() {
        return currentStrategy().clearContext();
    }
}
