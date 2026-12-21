package io.github.dk900912.oplog.context;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.Nullable;

import static io.github.dk900912.oplog.context.OperationLogContext.CURRENT_CONTENT;
import static io.github.dk900912.oplog.context.OperationLogContext.HAS_CURRENT_CONTENT;
import static io.github.dk900912.oplog.context.OperationLogContext.PREVIOUS_CONTENT;

/**
 * Public helper for business methods to supply before/after diff snapshots explicitly
 * without triggering extra database queries.
 * <p>
 * Safe to invoke outside an active {@link OperationLogContext} (becomes a no-op with a debug log).
 *
 * @author dukui
 */
public final class OperationLogDiffContext {

    private static final Logger logger = LoggerFactory.getLogger(OperationLogDiffContext.class);

    private OperationLogDiffContext() {}

    public static void putBefore(@Nullable Object before) {
        OperationLogContext context = OperationLogSynchronizationManager.getContext();
        if (context == null) {
            logger.debug("No active OperationLogContext; ignoring putBefore call.");
            return;
        }
        context.setAttribute(PREVIOUS_CONTENT, before);
    }

    public static void putAfter(@Nullable Object after) {
        OperationLogContext context = OperationLogSynchronizationManager.getContext();
        if (context == null) {
            logger.debug("No active OperationLogContext; ignoring putAfter call.");
            return;
        }
        context.setAttribute(HAS_CURRENT_CONTENT, Boolean.TRUE);
        context.setAttribute(CURRENT_CONTENT, after);
    }

    public static void putDiff(@Nullable Object before, @Nullable Object after) {
        putBefore(before);
        putAfter(after);
    }
}
