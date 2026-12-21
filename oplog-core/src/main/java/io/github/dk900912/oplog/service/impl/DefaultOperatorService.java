package io.github.dk900912.oplog.service.impl;

import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.service.OperatorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fallback {@link OperatorService} returning a fresh default system operator when no custom bean is provided.
 *
 * @author dukui
 */
public class DefaultOperatorService implements OperatorService {

    private static final Logger logger = LoggerFactory.getLogger(DefaultOperatorService.class);

    public DefaultOperatorService() {
        logger.warn("No custom OperatorService bean found; falling back to default operator [SYSTEM / system]. "
                + "Register an OperatorService bean to record actual user identities.");
    }

    @Override
    public Operator getOperator() {
        return new Operator("SYSTEM", "system");
    }
}
