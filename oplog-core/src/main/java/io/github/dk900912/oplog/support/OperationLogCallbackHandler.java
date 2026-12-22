package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.model.OperationLogInfo;
import org.aopalliance.intercept.MethodInvocation;
import org.jspecify.annotations.Nullable;

/**
 * Strategy interface for adapting an {@link OperationLogCallback} implementation into the
 * metadata, target invocation, and snapshot hooks consumed by {@link OperationLogTemplate}.
 * <p>
 * Custom handlers registered on {@link OperationLogTemplate} are evaluated before the
 * built-in handlers, allowing applications to support new callback types or override
 * default resolution behavior without modifying the template.
 *
 * @author dukui
 */
public interface OperationLogCallbackHandler {

    /**
     * Return whether this handler supports the given callback instance.
     *
     * @param callback the callback to inspect (never {@code null})
     * @return {@code true} if this handler can process the callback
     */
    boolean supports(OperationLogCallback<?, ?> callback);

    /**
     * Resolve the {@link OperationLogInfo} describing the audited operation for the given callback.
     *
     * @param callback the supported callback instance
     * @param context the active operation log context
     * @return the resolved operation log info (must not be {@code null})
     */
    OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context);

    /**
     * Return the underlying AOP {@link MethodInvocation}, if the callback wraps one.
     *
     * @param callback the supported callback instance
     * @return the method invocation, or {@code null} when not applicable
     */
    default @Nullable MethodInvocation resolveInvocation(OperationLogCallback<?, ?> callback) {
        return null;
    }

    /**
     * Return whether a before-execution snapshot should be resolved for the given callback and metadata.
     *
     * @param callback the supported callback instance
     * @param info the resolved operation log info
     * @return {@code true} if {@link #resolveBefore(OperationLogCallback, OperationLogInfo)} should be invoked
     */
    default boolean hasBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
        return false;
    }

    /**
     * Resolve the before-execution snapshot value for diffing.
     *
     * @param callback the supported callback instance
     * @param info the resolved operation log info
     * @return the snapshot value, or {@code null} if unavailable
     */
    default @Nullable Object resolveBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
        return null;
    }

    /**
     * Resolve the after-execution snapshot value for diffing.
     *
     * @param callback the supported callback instance
     * @param info the resolved operation log info
     * @param result the target execution return value, or {@code null}
     * @param succeeded {@code true} if the operation is considered successful
     * @return the snapshot value, or {@code null} if unavailable
     */
    default @Nullable Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                          @Nullable Object result, boolean succeeded) {
        return null;
    }
}
