package io.github.dk900912.oplog.autoconfigure;

import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperationResultAnalyzerService;
import io.github.dk900912.oplog.service.OperatorService;
import io.github.dk900912.oplog.service.impl.DefaultLogRecordPersistenceService;
import io.github.dk900912.oplog.service.impl.DefaultOperationResultAnalyzerService;
import io.github.dk900912.oplog.service.impl.DefaultOperatorService;
import io.github.dk900912.oplog.support.OperationLogTemplate;
import io.github.dk900912.oplog.support.diff.DefaultDiffEngine;
import io.github.dk900912.oplog.support.diff.DefaultTextDiffFormatter;
import io.github.dk900912.oplog.support.diff.DiffEngine;
import io.github.dk900912.oplog.support.diff.DiffFormatter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureOrder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import static io.github.dk900912.oplog.autoconfigure.OpLogProperties.OPLOG_PREFIX;

/**
 * Spring Boot auto-configuration for the operation logging starter.
 *
 * <p>Registers default fallback SPI beans ({@link OperationResultAnalyzerService},
 * {@link OperatorService}, {@link LogRecordPersistenceService}, {@link DiffEngine},
 * and {@link DiffFormatter}) and enables {@link OperationLogConfiguration} when
 * not already imported via {@link EnableOperationLog}.
 *
 * @author dukui
 */
@AutoConfiguration
@AutoConfigureOrder(Ordered.LOWEST_PRECEDENCE)
@ConditionalOnProperty(prefix = OPLOG_PREFIX, name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnClass(OperationLogTemplate.class)
@EnableConfigurationProperties(OpLogProperties.class)
public class OperationLogAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(OperationResultAnalyzerService.class)
    public OperationResultAnalyzerService operationResultAnalyzerService() {
        return new DefaultOperationResultAnalyzerService();
    }

    @Bean
    @ConditionalOnMissingBean(OperatorService.class)
    public OperatorService operatorService() {
        return new DefaultOperatorService();
    }

    @Bean
    @ConditionalOnMissingBean(LogRecordPersistenceService.class)
    public LogRecordPersistenceService logRecordPersistenceService() {
        return new DefaultLogRecordPersistenceService();
    }

    @Bean
    @ConditionalOnMissingBean(DiffEngine.class)
    public DiffEngine operationLogDiffEngine() {
        return new DefaultDiffEngine();
    }

    @Bean
    @ConditionalOnMissingBean(DiffFormatter.class)
    public DiffFormatter operationLogDiffFormatter() {
        return new DefaultTextDiffFormatter();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnMissingBean(OperationLogConfiguration.class)
    @EnableOperationLog
    public static class EnableOperationLogConfiguration {

    }
}
