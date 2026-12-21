package io.github.dk900912.oplog.service.impl;

import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

/**
 * Default {@link LogRecordPersistenceService} implementation that writes completed
 * operation log records to SLF4J at {@code INFO} level.
 *
 * @author dukui
 */
public class DefaultLogRecordPersistenceService implements LogRecordPersistenceService {
    private static final Logger logger = LoggerFactory.getLogger(DefaultLogRecordPersistenceService.class);

    @Override
    public void persist(LogRecord logRecord) {
        if (Objects.nonNull(logRecord)) {
            logger.info("0={======> {} <======}=0", logRecord);
        }
    }
}
