package io.github.dk900912.oplog.autoconfigure;

import io.github.dk900912.oplog.advisor.OperationLogPointcutAdvisor;
import io.github.dk900912.oplog.advisor.advice.OperationLogInterceptor;
import io.github.dk900912.oplog.advisor.pointcut.OperationLogPointcut;
import io.github.dk900912.oplog.context.OperationLogContextStrategy;
import io.github.dk900912.oplog.diff.DefaultDiffEngine;
import io.github.dk900912.oplog.diff.DefaultTextDiffFormatter;
import io.github.dk900912.oplog.diff.DiffEngine;
import io.github.dk900912.oplog.diff.DiffFormatter;
import io.github.dk900912.oplog.diff.DiffOptions;
import io.github.dk900912.oplog.diff.MaskerRegistry;
import io.github.dk900912.oplog.parser.EndpointResolver;
import io.github.dk900912.oplog.parser.RequestMappingParser;
import io.github.dk900912.oplog.service.LogRecordCustomizer;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperationResultAnalyzerService;
import io.github.dk900912.oplog.service.OperatorService;
import io.github.dk900912.oplog.service.impl.DefaultLogRecordPersistenceService;
import io.github.dk900912.oplog.service.impl.DefaultOperationResultAnalyzerService;
import io.github.dk900912.oplog.service.impl.DefaultOperatorService;
import io.github.dk900912.oplog.support.OperationLogCallbackHandler;
import io.github.dk900912.oplog.support.OperationLogTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportAware;
import org.springframework.context.annotation.Role;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotationAttributes;
import org.springframework.core.type.AnnotationMetadata;
import org.springframework.util.StringUtils;

import java.util.List;

import static io.github.dk900912.oplog.constant.Constants.ORDER;
import static io.github.dk900912.oplog.constant.Constants.TENANT;

/**
 * Core bean configuration imported by {@link EnableOperationLog}.
 * <p>
 * Default SPI beans are registered by {@link OperationLogAutoConfiguration} (after all user configurations)
 * to avoid {@code BeanDefinitionOverrideException}; when auto-configuration is disabled, this configuration
 * falls back lazily via {@link ObjectProvider}.
 *
 * @author dukui
 */
@Configuration(proxyBeanMethods = false)
public class OperationLogConfiguration implements ImportAware {

    private AnnotationAttributes enableOperationLog;

    private final ObjectProvider<OpLogProperties> opLogProperties;

    @Autowired
    public OperationLogConfiguration(ObjectProvider<OpLogProperties> opLogProperties) {
        this.opLogProperties = opLogProperties;
    }

    @Override
    public void setImportMetadata(AnnotationMetadata importMetadata) {
        this.enableOperationLog = AnnotationAttributes.fromMap(
                importMetadata.getAnnotationAttributes(EnableOperationLog.class.getName(), false));
        if (this.enableOperationLog == null) {
            throw new IllegalArgumentException(
                    "@EnableOperationLog is not present on importing class " + importMetadata.getClassName());
        }
    }

    @Bean
    @ConditionalOnMissingBean(OperationLogTemplate.class)
    public OperationLogTemplate operationLogTemplate(ObjectProvider<OperatorService> operatorService,
                                                     ObjectProvider<LogRecordPersistenceService> logRecordPersistenceService,
                                                     ObjectProvider<OperationResultAnalyzerService> operationResultAnalyzerService,
                                                     ObjectProvider<MaskerRegistry> maskerRegistry,
                                                     ObjectProvider<DiffEngine> diffEngine,
                                                     ObjectProvider<DiffFormatter> diffFormatter,
                                                     ObjectProvider<EndpointResolver> endpointResolver,
                                                     ObjectProvider<LogRecordCustomizer> logRecordCustomizers,
                                                     ObjectProvider<OperationLogCallbackHandler> callbackHandlers,
                                                     ObjectProvider<OperationLogContextStrategy> contextStrategy) {
        OpLogProperties properties = this.opLogProperties.getIfAvailable();
        OperationLogTemplate template = new OperationLogTemplate(selectTenant(properties));
        template.setOperatorService(operatorService.getIfAvailable(DefaultOperatorService::new));
        template.setLogRecordPersistenceService(logRecordPersistenceService.getIfAvailable(DefaultLogRecordPersistenceService::new));
        template.setOperationResultAnalyzerService(operationResultAnalyzerService.getIfAvailable(DefaultOperationResultAnalyzerService::new));
        template.setDiffEngine(diffEngine.getIfAvailable(
                () -> new DefaultDiffEngine(maskerRegistry.getIfAvailable(MaskerRegistry::defaults))));
        template.setDiffFormatter(diffFormatter.getIfAvailable(DefaultTextDiffFormatter::new));
        template.setEndpointResolver(endpointResolver.getIfAvailable(RequestMappingParser::new));
        template.setLogRecordCustomizers(logRecordCustomizers.orderedStream().toList());
        List<OperationLogCallbackHandler> orderedHandlers = callbackHandlers.orderedStream().toList();
        if (!orderedHandlers.isEmpty()) {
            template.setCallbackHandlers(orderedHandlers);
        }
        OperationLogContextStrategy strategy = contextStrategy.getIfAvailable();
        if (strategy != null) {
            template.setContextStrategy(strategy);
        }
        if (properties != null && properties.getDiff() != null) {
            template.setDiffOptions(properties.getDiff().toDiffOptions());
            template.setDiffOnFailure(properties.getDiff().isDiffOnFailure());
        } else {
            template.setDiffOptions(DiffOptions.defaults());
        }
        return template;
    }

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    @ConditionalOnMissingBean(OperationLogPointcutAdvisor.class)
    public OperationLogPointcutAdvisor operationLogPointcutAdvisor(OperationLogTemplate operationLogTemplate) {
        OperationLogPointcutAdvisor advisor = new OperationLogPointcutAdvisor();
        advisor.setPointcut(new OperationLogPointcut());
        advisor.setAdvice(new OperationLogInterceptor(operationLogTemplate));
        advisor.setOrder(selectOrder(this.opLogProperties.getIfAvailable()));
        return advisor;
    }

    private String selectTenant(OpLogProperties properties) {
        if (properties != null && StringUtils.hasText(properties.getTenant())) {
            return properties.getTenant().trim();
        }
        return this.enableOperationLog == null ? "" : this.enableOperationLog.getString(TENANT);
    }

    private Integer selectOrder(OpLogProperties properties) {
        if (properties != null && properties.getAdvisor() != null && properties.getAdvisor().getOrder() != null) {
            return properties.getAdvisor().getOrder();
        }
        if (this.enableOperationLog == null) {
            return Ordered.LOWEST_PRECEDENCE;
        }
        Integer annotationOrder = this.enableOperationLog.getNumber(ORDER);
        return annotationOrder == null ? Ordered.LOWEST_PRECEDENCE : annotationOrder;
    }
}
