package io.github.dk900912.oplog.context;

import org.springframework.core.AttributeAccessor;

/**
 * Per-invocation context holding operation log metadata, diff snapshots, and an optional
 * reference to the enclosing parent context for nested {@code @OperationLog} invocations.
 *
 * @author dukui
 */
public interface OperationLogContext extends AttributeAccessor {

    String OPERATION_LOG_INFO = "context.operation_log_info";

    String PREVIOUS_CONTENT = "context.previous_content";

    String CURRENT_CONTENT = "context.current_content";

    String HAS_CURRENT_CONTENT = "context.has_current_content";

    OperationLogContext getParent();

}
