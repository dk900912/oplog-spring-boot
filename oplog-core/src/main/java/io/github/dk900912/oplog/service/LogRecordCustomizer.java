package io.github.dk900912.oplog.service;

import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.model.LogRecord;

/**
 * Strategy interface for customizing or enriching a {@link LogRecord} with additional
 * contextual metadata (such as trace IDs, client IP addresses, or custom extension entries)
 * before it is persisted.
 *
 * @author dukui
 */
@FunctionalInterface
public interface LogRecordCustomizer {

    /**
     * Customize the given operation log record using the associated execution context.
     *
     * @param logRecord the mutable operation log record to enrich
     * @param context the operation log context associated with the invocation
     */
    void customize(LogRecord logRecord, OperationLogContext context);

}
