package io.github.dk900912.oplog.context;

/**
 * Default {@link OperationLogContextStrategy} storing contexts in a {@link ThreadLocal} stack.
 * <p>
 * Restores the enclosing parent context on {@link #clearContext()}, and removes the
 * {@link ThreadLocal} entry when unwinding the root context to prevent thread-pool leaks.
 *
 * @author dukui
 */
public class ThreadLocalOperationLogContextStrategy implements OperationLogContextStrategy {

    private static final ThreadLocal<OperationLogContext> CONTEXT = new ThreadLocal<>();

    ThreadLocalOperationLogContextStrategy() {}

    @Override
    public OperationLogContext clearContext() {
        OperationLogContext value = getContext();
        OperationLogContext parent = value == null ? null : value.getParent();
        if (parent == null) {
            CONTEXT.remove();
        } else {
            CONTEXT.set(parent);
        }
        return value;
    }

    @Override
    public OperationLogContext getContext() {
        return CONTEXT.get();
    }

    @Override
    public OperationLogContext setContext(OperationLogContext context) {
        OperationLogContext oldContext = getContext();
        if (context == null) {
            CONTEXT.remove();
        } else {
            CONTEXT.set(context);
        }
        return oldContext;
    }

}
