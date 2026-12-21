package io.github.dk900912.oplog.service.impl;

import io.github.dk900912.oplog.service.OperationResultAnalyzerService;

import java.util.Objects;

/**
 * Default {@link OperationResultAnalyzerService} implementation that marks an operation
 * as successful whenever no exception was thrown.
 *
 * @author dukui
 */
public class DefaultOperationResultAnalyzerService implements OperationResultAnalyzerService {

    @Override
    public boolean isSuccess(Throwable throwable, Object result) {
        return Objects.isNull(throwable);
    }
}
