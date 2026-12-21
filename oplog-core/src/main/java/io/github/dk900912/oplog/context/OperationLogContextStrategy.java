package io.github.dk900912.oplog.context;

/**
 * Strategy interface defining how the active {@link OperationLogContext} is stored and cleared
 * for the current execution thread or context.
 *
 * @author dukui
 */
public interface OperationLogContextStrategy {

    OperationLogContext clearContext();

    OperationLogContext getContext();

    OperationLogContext setContext(OperationLogContext context);

}
