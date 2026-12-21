package io.github.dk900912.oplog.service;

import io.github.dk900912.oplog.model.Operator;

/**
 * Strategy interface for resolving the current {@link Operator} executing an audited operation.
 *
 * @author dukui
 */
public interface OperatorService {

    /**
     * Return the operator associated with the current execution context.
     *
     * @return the current operator
     */
    Operator getOperator();
}
