package io.github.dk900912.oplog.autoconfigure;

import io.github.dk900912.oplog.advisor.OperationLogPointcutAdvisor;
import io.github.dk900912.oplog.advisor.advice.OperationLogInterceptor;
import io.github.dk900912.oplog.advisor.pointcut.OperationLogPointcut;
import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.diff.ChangeType;
import io.github.dk900912.oplog.diff.DiffEngine;
import io.github.dk900912.oplog.diff.DiffField;
import io.github.dk900912.oplog.diff.DiffFormatter;
import io.github.dk900912.oplog.diff.FieldDiff;
import io.github.dk900912.oplog.diff.MaskerRegistry;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.OperationLogInfo;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.parser.EndpointResolver;
import io.github.dk900912.oplog.service.LogRecordCustomizer;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperationResultAnalyzerService;
import io.github.dk900912.oplog.service.OperatorService;
import io.github.dk900912.oplog.support.OperationLogCallback;
import io.github.dk900912.oplog.support.OperationLogCallbackHandler;
import io.github.dk900912.oplog.support.OperationLogTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class OperationLogAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AopAutoConfiguration.class, OperationLogAutoConfiguration.class));

    @Test
    void shouldApplyAllDiffPropertiesEndToEndAndIgnoreConfiguredFields() {
        contextRunner
                .withPropertyValues(
                        "spring.oplog.tenant=billing",
                        "spring.oplog.advisor.order=10",
                        "spring.oplog.diff.mode=TOP_LEVEL",
                        "spring.oplog.diff.treat-null-as-empty=false",
                        "spring.oplog.diff.max-string-length=5",
                        "spring.oplog.diff.ignore-fields=updateTime,version"
                )
                .withUserConfiguration(PropertyBehaviorConfig.class)
                .run(context -> {
                    assertThat(context.getBean(OperationLogPointcutAdvisor.class).getOrder()).isEqualTo(10);
                    RichService service = context.getBean(RichService.class);
                    InMemoryPersistence persistence = context.getBean(InMemoryPersistence.class);

                    service.update(1L, new RichDto("123456789", "t2", 2, "", new Nested("sh")));

                    LogRecord record = persistence.records.get(0);
                    assertThat(record.getTenant()).isEqualTo("billing");
                    assertThat(record.getContentDiff()).extracting(FieldDiff::path)
                            .containsExactlyInAnyOrder("title", "note", "nested");
                    assertThat(record.getContentDiff()).anySatisfy(d -> {
                        assertThat(d.path()).isEqualTo("title");
                        assertThat(d.after()).isEqualTo("12345...");
                    });
                    assertThat(record.getContentDiff()).anySatisfy(d -> {
                        assertThat(d.path()).isEqualTo("note");
                        assertThat(d.changeType()).isEqualTo(ChangeType.ADDED);
                    });
                });
    }

    @Test
    void shouldCoexistWithUserEnableOperationLogAndSupportPartialYamlOverride() {
        // Auto-configuration must NOT shadow user's @EnableOperationLog(tenant="demo", order=77)
        // even when AnnotationConfig is registered BEFORE DefaultOperatorConfig!
        contextRunner
                .withUserConfiguration(AnnotationConfig.class, DefaultOperatorConfig.class)
                .run(context -> {
                    assertThat(context.getBean(OperationLogPointcutAdvisor.class).getOrder()).isEqualTo(77);
                    OrderService service = context.getBean(OrderService.class);
                    InMemoryPersistence persistence = context.getBean(InMemoryPersistence.class);
                    service.updateOrder(3L, "done");

                    LogRecord record = persistence.records.get(0);
                    assertThat(record.getTenant()).isEqualTo("demo");
                    // DefaultOperatorService fallback
                    assertThat(record.getOperatorId()).isEqualTo("SYSTEM");
                    assertThat(record.getOperatorName()).isEqualTo("system");
                });

        // Partial override: YAML sets tenant only (order kept from annotation)
        contextRunner
                .withPropertyValues("spring.oplog.tenant=yaml-tenant")
                .withUserConfiguration(DefaultOperatorConfig.class, AnnotationConfig.class)
                .run(context -> {
                    assertThat(context.getBean(OperationLogPointcutAdvisor.class).getOrder()).isEqualTo(77);
                    context.getBean(OrderService.class).updateOrder(4L, "done");
                    assertThat(context.getBean(InMemoryPersistence.class).records.get(0).getTenant())
                            .isEqualTo("yaml-tenant");
                });
    }

    @Test
    void shouldExecuteEndToEndDeclarativeDiffWithAopProxyEvenWithoutSpringWeb() {
        contextRunner
                .withClassLoader(new FilteredClassLoader("org.springframework.web"))
                .withUserConfiguration(SampleAppConfig.class)
                .run(context -> {
                    OrderService orderService = context.getBean(OrderService.class);
                    InMemoryPersistence persistence = context.getBean(InMemoryPersistence.class);

                    orderService.updateOrder(5L, "paid");

                    assertThat(persistence.records).hasSize(1);
                    LogRecord record = persistence.records.get(0);
                    assertThat(record.getBizNo()).isEqualTo("5");
                    assertThat(record.getOperatorId()).isEqualTo("u1");
                    assertThat(record.getOperatorName()).isEqualTo("Bob");
                    assertThat(record.getOperationCategory()).isEqualTo(BizCategory.UPDATE);
                    assertThat(record.getOperationTarget()).isEqualTo("ORDER");
                    assertThat(record.isOperationResult()).isTrue();
                    assertThat(record.getRequestMapping()).isNull();
                    assertThat(record.getContentDiff()).hasSize(1);
                    assertThat(record.getContentDiffText()).contains("status").contains("unpaid").contains("paid");
                });
    }

    @Test
    void shouldSupportJdkDynamicProxyWithAnnotationOnImplementationClass() {
        contextRunner
                .withUserConfiguration(JdkProxyConfig.class)
                .run(context -> {
                    PaymentGateway rawTarget = new PaymentGatewayImpl();
                    org.springframework.aop.framework.ProxyFactory proxyFactory =
                            new org.springframework.aop.framework.ProxyFactory(rawTarget);
                    proxyFactory.setInterfaces(PaymentGateway.class);
                    proxyFactory.setProxyTargetClass(false);
                    proxyFactory.addAdvisor(context.getBean(OperationLogPointcutAdvisor.class));
                    PaymentGateway gateway = (PaymentGateway) proxyFactory.getProxy();

                    InMemoryPersistence persistence = context.getBean(InMemoryPersistence.class);

                    assertThat(org.springframework.aop.support.AopUtils.isJdkDynamicProxy(gateway)).isTrue();
                    gateway.pay(88L, "SUCCESS");

                    assertThat(persistence.records).hasSize(1);
                    LogRecord record = persistence.records.get(0);
                    assertThat(record.getOperationTarget()).isEqualTo("PAYMENT");
                    assertThat(record.getBizNo()).isEqualTo("88");
                    assertThat(record.getContentDiff()).hasSize(1);
                    assertThat(record.getContentDiff().get(0).after()).isEqualTo("SUCCESS");
                });
    }

    @Test
    void shouldDisableAutoConfigurationWhenPropertyIsFalseOrTemplateMissing() {
        contextRunner
                .withPropertyValues("spring.oplog.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(OperationLogTemplate.class);
                    assertThat(context).doesNotHaveBean(OperationLogPointcutAdvisor.class);
                    assertThat(context).doesNotHaveBean(DiffEngine.class);
                    assertThat(context).doesNotHaveBean(DiffFormatter.class);
                    assertThat(context).doesNotHaveBean(OperatorService.class);
                });

        contextRunner
                .withClassLoader(new FilteredClassLoader(OperationLogTemplate.class))
                .run(context -> assertThat(context).doesNotHaveBean(OperationLogPointcutAdvisor.class));
    }

    @Test
    void shouldSkipBeforeSpelWhenDiffDisabledAndInvokeCustomSpiBeansWhenEnabled() {
        contextRunner
                .withPropertyValues("spring.oplog.diff.enabled=false")
                .withUserConfiguration(SampleAppConfig.class)
                .run(context -> {
                    OrderRepo repo = context.getBean(OrderRepo.class);
                    OrderService orderService = context.getBean(OrderService.class);
                    InMemoryPersistence persistence = context.getBean(InMemoryPersistence.class);

                    orderService.updateOrder(7L, "shipped");
                    assertThat(repo.calls.get()).isZero();
                    LogRecord record = persistence.records.get(0);
                    assertThat(record.getPreviousContent()).isNull();
                    assertThat(record.getCurrentContent()).isNull();
                    assertThat(record.getContentDiff()).isEmpty();
                });

        contextRunner
                .withUserConfiguration(SampleAppConfig.class, CustomSpiConfig.class)
                .run(context -> {
                    CustomSpiConfig.diffCalls.set(0);
                    CustomSpiConfig.formatterCalls.set(0);
                    CustomSpiConfig.analyzerCalls.set(0);

                    context.getBean(OrderService.class).updateOrder(9L, "completed");
                    LogRecord record = context.getBean(InMemoryPersistence.class).records.get(0);

                    assertThat(CustomSpiConfig.diffCalls.get()).isEqualTo(1);
                    assertThat(CustomSpiConfig.formatterCalls.get()).isEqualTo(1);
                    assertThat(CustomSpiConfig.analyzerCalls.get()).isEqualTo(1);
                    assertThat(record.getContentDiffText()).isEqualTo("CUSTOM_FORMATTED");
                });
    }

    @Test
    void shouldOverrideDefaultOperationLogTemplateWhenUserBeanProvided() {
        contextRunner
                .withUserConfiguration(SampleAppConfig.class, CustomTemplateConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(OperationLogTemplate.class);
                    OperationLogTemplate template = context.getBean(OperationLogTemplate.class);
                    assertThat(template).isSameAs(context.getBean("customOperationLogTemplate"));

                    context.getBean(OrderService.class).updateOrder(10L, "paid");
                    List<LogRecord> records = context.getBean(InMemoryPersistence.class).records;
                    assertThat(records).hasSize(1);
                    assertThat(records.get(0).getTenant()).isEqualTo("custom-tenant");
                });
    }

    @Test
    void shouldOverrideDefaultOperationLogPointcutAdvisorWhenUserBeanProvided() {
        contextRunner
                .withUserConfiguration(SampleAppConfig.class, CustomAdvisorConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(OperationLogPointcutAdvisor.class);
                    OperationLogPointcutAdvisor advisor = context.getBean(OperationLogPointcutAdvisor.class);
                    assertThat(advisor).isSameAs(context.getBean("customOperationLogPointcutAdvisor"));
                    assertThat(advisor.getOrder()).isEqualTo(123);
                });
    }

    @Test
    void shouldAutoDiscoverAndExecuteLogRecordCustomizersInOrder() {
        contextRunner
                .withUserConfiguration(SampleAppConfig.class, CustomizerConfig.class)
                .run(context -> {
                    CustomizerConfig.executionOrder.clear();
                    context.getBean(OrderService.class).updateOrder(11L, "paid");

                    List<LogRecord> records = context.getBean(InMemoryPersistence.class).records;
                    assertThat(records).hasSize(1);
                    assertThat(CustomizerConfig.executionOrder).containsExactly("first", "second");
                    assertThat(records.get(0).getExtensions())
                            .containsEntry("firstApplied", true)
                            .containsEntry("order", "second");
                });
    }

    @Test
    void shouldAutoRegisterCustomOperationLogCallbackHandler() {
        contextRunner
                .withUserConfiguration(SampleAppConfig.class, CustomCallbackHandlerConfig.class)
                .run(context -> {
                    OperationLogTemplate template = context.getBean(OperationLogTemplate.class);
                    InMemoryPersistence persistence = context.getBean(InMemoryPersistence.class);

                    CustomCallback callback = new CustomCallback("CB-42");
                    String result = template.execute(callback);

                    assertThat(result).isEqualTo("handled-CB-42");
                    assertThat(persistence.records).hasSize(1);
                    LogRecord record = persistence.records.get(0);
                    assertThat(record.getOperationCategory()).isEqualTo(BizCategory.UPDATE);
                    assertThat(record.getOperationTarget()).isEqualTo("CUSTOM_CB");
                    assertThat(record.getBizNo()).isEqualTo("CB-42");
                    assertThat(record.isOperationResult()).isTrue();
                });
    }

    @Test
    void shouldOverrideDefaultMaskerRegistryAndMaskCustomMaskName() {
        contextRunner
                .withUserConfiguration(CustomMaskerRegistryConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(MaskerRegistry.class);
                    assertThat(context.getBean(MaskerRegistry.class))
                            .isSameAs(context.getBean("customMaskerRegistry"));

                    context.getBean(TokenService.class).rotate(12L, "secret-token-new");

                    List<LogRecord> records = context.getBean(InMemoryPersistence.class).records;
                    assertThat(records).hasSize(1);
                    LogRecord record = records.get(0);
                    assertThat(record.getContentDiff()).hasSize(1);
                    FieldDiff diff = record.getContentDiff().get(0);
                    assertThat(diff.path()).isEqualTo("apiToken");
                    assertThat(diff.before()).isEqualTo("tok_***:old");
                    assertThat(diff.after()).isEqualTo("tok_***:new");
                });
    }

    @Test
    void shouldOverrideDefaultEndpointResolverAndPopulateRequestMapping() {
        contextRunner
                .withUserConfiguration(SampleAppConfig.class, CustomEndpointResolverConfig.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(EndpointResolver.class);
                    assertThat(context.getBean(EndpointResolver.class))
                            .isSameAs(context.getBean("customEndpointResolver"));

                    context.getBean(OrderService.class).updateOrder(13L, "paid");

                    List<LogRecord> records = context.getBean(InMemoryPersistence.class).records;
                    assertThat(records).hasSize(1);
                    assertThat(records.get(0).getRequestMapping()).isEqualTo("CUSTOM updateOrder");
                });
    }

    @Test
    void shouldPopulateOperationCategoryCodeAndEffectiveCategoryCode() {
        contextRunner
                .withUserConfiguration(ApprovalAppConfig.class)
                .run(context -> {
                    context.getBean(ApprovalService.class).approve(21L);

                    List<LogRecord> records = context.getBean(InMemoryPersistence.class).records;
                    assertThat(records).hasSize(1);
                    LogRecord record = records.get(0);
                    assertThat(record.getOperationCategory()).isEqualTo(BizCategory.CUSTOM);
                    assertThat(record.getOperationCategoryCode()).isEqualTo("APPROVE");
                    assertThat(record.effectiveCategoryCode()).isEqualTo("APPROVE");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableOperationLog(tenant = "demo", order = 77)
    static class AnnotationConfig {}

    @Configuration(proxyBeanMethods = false)
    static class DefaultOperatorConfig {
        @Bean
        InMemoryPersistence logRecordPersistenceService() {
            return new InMemoryPersistence();
        }

        @Bean
        OrderRepo orderRepo() {
            return new OrderRepo();
        }

        @Bean
        OrderService orderService() {
            return new OrderService();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class SampleAppConfig {
        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u1", "Bob");
        }

        @Bean
        InMemoryPersistence logRecordPersistenceService() {
            return new InMemoryPersistence();
        }

        @Bean
        OrderRepo orderRepo() {
            return new OrderRepo();
        }

        @Bean
        OrderService orderService() {
            return new OrderService();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class PropertyBehaviorConfig {
        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u1", "Bob");
        }

        @Bean
        InMemoryPersistence logRecordPersistenceService() {
            return new InMemoryPersistence();
        }

        @Bean
        RichRepo richRepo() {
            return new RichRepo();
        }

        @Bean
        RichService richService() {
            return new RichService();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomSpiConfig {
        static final AtomicInteger diffCalls = new AtomicInteger();
        static final AtomicInteger formatterCalls = new AtomicInteger();
        static final AtomicInteger analyzerCalls = new AtomicInteger();

        @Bean
        DiffEngine customDiffEngine() {
            return (before, after, options) -> {
                diffCalls.incrementAndGet();
                return List.of(new FieldDiff("f", "f", "F", ChangeType.CHANGED, "a", "b", null, null));
            };
        }

        @Bean
        DiffFormatter customDiffFormatter() {
            return diffs -> {
                formatterCalls.incrementAndGet();
                return "CUSTOM_FORMATTED";
            };
        }

        @Bean
        OperationResultAnalyzerService customAnalyzer() {
            return (throwable, result) -> {
                analyzerCalls.incrementAndGet();
                return throwable == null;
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class JdkProxyConfig {
        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u2", "Carol");
        }

        @Bean
        InMemoryPersistence logRecordPersistenceService() {
            return new InMemoryPersistence();
        }

        @Bean
        PaymentRepo paymentRepo() {
            return new PaymentRepo();
        }

        @Bean
        PaymentGateway paymentGateway() {
            return new PaymentGatewayImpl();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomTemplateConfig {
        @Bean
        OperationLogTemplate customOperationLogTemplate(OperatorService operatorService,
                                                        LogRecordPersistenceService logRecordPersistenceService,
                                                        OperationResultAnalyzerService operationResultAnalyzerService) {
            OperationLogTemplate template = new OperationLogTemplate("custom-tenant");
            template.setOperatorService(operatorService);
            template.setLogRecordPersistenceService(logRecordPersistenceService);
            template.setOperationResultAnalyzerService(operationResultAnalyzerService);
            return template;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomAdvisorConfig {
        @Bean
        OperationLogPointcutAdvisor customOperationLogPointcutAdvisor(OperationLogTemplate operationLogTemplate) {
            OperationLogPointcutAdvisor advisor = new OperationLogPointcutAdvisor();
            advisor.setPointcut(new OperationLogPointcut());
            advisor.setAdvice(new OperationLogInterceptor(operationLogTemplate));
            advisor.setOrder(123);
            return advisor;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomizerConfig {
        static final List<String> executionOrder = new ArrayList<>();

        @Bean
        @Order(20)
        LogRecordCustomizer secondCustomizer() {
            return (logRecord, context) -> {
                executionOrder.add("second");
                logRecord.putExtension("order", "second");
            };
        }

        @Bean
        @Order(10)
        LogRecordCustomizer firstCustomizer() {
            return (logRecord, context) -> {
                executionOrder.add("first");
                logRecord.putExtension("firstApplied", true);
                logRecord.putExtension("order", "first");
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomCallbackHandlerConfig {
        @Bean
        OperationLogCallbackHandler customCallbackHandler() {
            return new OperationLogCallbackHandler() {
                @Override
                public boolean supports(OperationLogCallback<?, ?> callback) {
                    return callback instanceof CustomCallback;
                }

                @Override
                public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
                    CustomCallback custom = (CustomCallback) callback;
                    return new OperationLogInfo(BizCategory.UPDATE, "CUSTOM_CB", custom.getBizNo(), null, null);
                }
            };
        }
    }

    static class CustomCallback implements OperationLogCallback<String, RuntimeException> {
        private final String bizNo;

        CustomCallback(String bizNo) {
            this.bizNo = bizNo;
        }

        String getBizNo() {
            return bizNo;
        }

        @Override
        public String doWithOperationLog(OperationLogContext context) {
            return "handled-" + bizNo;
        }
    }

    static class InMemoryPersistence implements LogRecordPersistenceService {
        final List<LogRecord> records = new ArrayList<>();

        @Override
        public void persist(LogRecord logRecord) {
            records.add(logRecord);
        }
    }

    public record OrderSnapshot(Long id, String status) {}

    public static class OrderRepo {
        final AtomicInteger calls = new AtomicInteger();

        public OrderSnapshot findById(Long id) {
            calls.incrementAndGet();
            return new OrderSnapshot(id, "unpaid");
        }
    }

    public static class OrderService {
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "ORDER",
                bizNo = "#id",
                before = "@orderRepo.findById(#id)",
                after = "#result"
        )
        public OrderSnapshot updateOrder(Long id, String status) {
            return new OrderSnapshot(id, status);
        }
    }

    public record Nested(String city) {}

    public record RichDto(String title, String updateTime, int version, String note, Nested nested) {}

    public static class RichRepo {
        public RichDto find(Long id) {
            return new RichDto("old", "t1", 1, null, new Nested("bj"));
        }
    }

    public static class RichService {
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "RICH",
                bizNo = "#id",
                before = "@richRepo.find(#id)",
                after = "#result"
        )
        public RichDto update(Long id, RichDto req) {
            return req;
        }
    }

    public interface PaymentGateway {
        PaymentSnapshot pay(Long id, String status);
    }

    public record PaymentSnapshot(Long id, String status) {}

    public static class PaymentRepo {
        public PaymentSnapshot find(Long id) {
            return new PaymentSnapshot(id, "PENDING");
        }
    }

    public static class PaymentGatewayImpl implements PaymentGateway {
        @Override
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "PAYMENT",
                bizNo = "#id",
                before = "@paymentRepo.find(#id)",
                after = "#result"
        )
        public PaymentSnapshot pay(Long id, String status) {
            return new PaymentSnapshot(id, status);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomMaskerRegistryConfig {
        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u3", "Dana");
        }

        @Bean
        InMemoryPersistence logRecordPersistenceService() {
            return new InMemoryPersistence();
        }

        @Bean
        MaskerRegistry customMaskerRegistry() {
            return MaskerRegistry.defaults().register("API_TOKEN", value -> {
                if (value == null) {
                    return null;
                }
                String text = value.toString();
                String suffix = text.length() <= 3 ? text : text.substring(text.length() - 3);
                return "tok_***:" + suffix;
            });
        }

        @Bean
        TokenRepo tokenRepo() {
            return new TokenRepo();
        }

        @Bean
        TokenService tokenService() {
            return new TokenService();
        }
    }

    public record TokenSnapshot(@DiffField(name = "API Token", maskName = "API_TOKEN") String apiToken) {}

    public static class TokenRepo {
        public TokenSnapshot find(Long id) {
            return new TokenSnapshot("secret-token-old");
        }
    }

    public static class TokenService {
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "TOKEN",
                bizNo = "#id",
                before = "@tokenRepo.find(#id)",
                after = "#result"
        )
        public TokenSnapshot rotate(Long id, String newToken) {
            return new TokenSnapshot(newToken);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomEndpointResolverConfig {
        @Bean
        EndpointResolver customEndpointResolver() {
            return (method, targetClass) -> "CUSTOM " + method.getName();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ApprovalAppConfig {
        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u4", "Eve");
        }

        @Bean
        InMemoryPersistence logRecordPersistenceService() {
            return new InMemoryPersistence();
        }

        @Bean
        ApprovalService approvalService() {
            return new ApprovalService();
        }
    }

    public static class ApprovalService {
        @OperationLog(
                bizCategoryCode = "APPROVE",
                bizTarget = "CONTRACT",
                bizNo = "#id"
        )
        public void approve(Long id) {
            // no-op
        }
    }
}
