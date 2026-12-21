package io.github.dk900912.oplog.autoconfigure;

import io.github.dk900912.oplog.advisor.OperationLogPointcutAdvisor;
import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperatorService;
import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.aop.AopAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FullLifecycleIntegrationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AopAutoConfiguration.class, OperationLogAutoConfiguration.class));

    @Test
    void shouldRegisterAutoConfigurationInSpringBootImportsFile() throws Exception {
        ClassPathResource resource = new ClassPathResource(
                "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports");
        assertThat(resource.exists()).isTrue();
        String content = new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(content).contains(OperationLogAutoConfiguration.class.getName());
    }

    @Test
    void shouldRespectAdvisorOrderRelativeToAnotherRealInterceptor() {
        // Case 1: oplog order=10 < other order=100 -> oplog wraps OUTSIDE (persistence runs after other finishes)
        contextRunner
                .withPropertyValues("spring.oplog.advisor.order=10")
                .withUserConfiguration(AdvisorOrderConfig.class)
                .run(context -> {
                    List<String> trace = context.getBean("trace", List.class);
                    context.getBean(OrderedService.class).run();
                    assertThat(trace).containsExactly("other-before", "biz", "other-after", "oplog-persist");
                });

        // Case 2: oplog order=200 > other order=100 -> oplog runs INSIDE (persistence runs before other exits)
        contextRunner
                .withPropertyValues("spring.oplog.advisor.order=200")
                .withUserConfiguration(AdvisorOrderConfig.class)
                .run(context -> {
                    List<String> trace = context.getBean("trace", List.class);
                    context.getBean(OrderedService.class).run();
                    assertThat(trace).containsExactly("other-before", "biz", "oplog-persist", "other-after");
                });
    }

    @Test
    void shouldSupportBlankTenantFallbackAndYamlOrderOnlyOverrideAndManualDisable() {
        // Blank YAML tenant falls back to @EnableOperationLog(tenant="demo"); YAML order overrides annotation order
        contextRunner
                .withPropertyValues("spring.oplog.tenant=   ", "spring.oplog.advisor.order=15")
                .withUserConfiguration(BasicSpiConfig.class, AnnotationTenantOrderConfig.class)
                .run(context -> {
                    assertThat(context.getBean(OperationLogPointcutAdvisor.class).getOrder()).isEqualTo(15);
                    context.getBean(OrderedService.class).run();
                    assertThat(context.getBean(ListPersistence.class).records.get(0).getTenant()).isEqualTo("demo");
                });

        // spring.oplog.enabled=false disables auto-config, yet manual @EnableOperationLog still works
        contextRunner
                .withPropertyValues("spring.oplog.enabled=false")
                .withUserConfiguration(BasicSpiConfig.class, AnnotationTenantOrderConfig.class)
                .run(context -> {
                    assertThat(context.getBean(OperationLogPointcutAdvisor.class).getOrder()).isEqualTo(77);
                    context.getBean(OrderedService.class).run();
                    assertThat(context.getBean(ListPersistence.class).records).hasSize(1);
                });
    }

    @Test
    void shouldRecordDiffOnFailureWhenDiffOnFailureEnabledAndHandleVoidAndMissingParamAndSubclass() throws Exception {
        ListPersistence persistence = new ListPersistence();
        ItemRepo repo = new ItemRepo();

        // Build full MockMvc on a standalone controller with diffOnFailure=true
        contextRunner
                .withPropertyValues(
                        "spring.oplog.diff.diff-on-failure=true",
                        "spring.oplog.tenant=lifecycle"
                )
                .withBean(OperatorService.class, () -> () -> new Operator("u", "U"))
                .withBean(LogRecordPersistenceService.class, () -> persistence)
                .withBean("itemRepo", ItemRepo.class, () -> repo)
                .withBean(SubController.class, () -> new SubController(repo))
                .run(context -> {
                    SubController controller = context.getBean(SubController.class);
                    MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller).build();

                    // 1. Missing required query parameter rejected by Spring MVC BEFORE AOP -> 0 records
                    mockMvc.perform(get("/sub/req-param"))
                            .andExpect(status().isBadRequest());
                    assertThat(persistence.records).isEmpty();

                    // 2. Void controller mutates repo with after="@itemRepo.find(#id)"
                    mockMvc.perform(put("/sub/void/1?name=updated-void"))
                            .andExpect(status().isOk());
                    assertThat(persistence.records).hasSize(1);
                    LogRecord voidRec = persistence.records.get(0);
                    assertThat(voidRec.getRequestMapping()).isEqualTo("PUT /sub/void/{id}");
                    assertThat(voidRec.getContentDiff()).hasSize(1);
                    assertThat(voidRec.getContentDiff().get(0).before()).isEqualTo("init");
                    assertThat(voidRec.getContentDiff().get(0).after()).isEqualTo("updated-void");

                    // 3. Throwing controller mutates repo with diff-on-failure=true -> failure diff recorded
                    persistence.records.clear();
                    assertThatThrownBy(() -> mockMvc.perform(put("/sub/fail/1?name=dirty-write")))
                            .hasCauseInstanceOf(IllegalStateException.class);
                    assertThat(persistence.records).hasSize(1);
                    LogRecord failRec = persistence.records.get(0);
                    assertThat(failRec.isOperationResult()).isFalse();
                    assertThat(failRec.getContentDiff()).hasSize(1);
                    assertThat(failRec.getContentDiff().get(0).before()).isEqualTo("updated-void");
                    assertThat(failRec.getContentDiff().get(0).after()).isEqualTo("dirty-write");

                    // 4. Unoverridden method inherited from BaseController inherits subclass path "/sub"
                    persistence.records.clear();
                    mockMvc.perform(get("/sub/base-get/1"))
                            .andExpect(status().isOk());
                    assertThat(persistence.records).hasSize(1);
                    assertThat(persistence.records.get(0).getRequestMapping()).isEqualTo("GET /sub/base-get/{id}");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableOperationLog(tenant = "demo", order = 77)
    static class AnnotationTenantOrderConfig {}

    @Configuration(proxyBeanMethods = false)
    static class BasicSpiConfig {
        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u", "User");
        }

        @Bean
        ListPersistence logRecordPersistenceService() {
            return new ListPersistence();
        }

        @Bean
        OrderedService orderedService() {
            return new OrderedService(new ArrayList<>());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class AdvisorOrderConfig {
        @Bean
        List<String> trace() {
            return new ArrayList<>();
        }

        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u", "User");
        }

        @Bean
        LogRecordPersistenceService logRecordPersistenceService(List<String> trace) {
            return record -> trace.add("oplog-persist");
        }

        @Bean
        OrderedService orderedService(List<String> trace) {
            return new OrderedService(trace);
        }

        @Bean
        @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
        DefaultPointcutAdvisor otherAdvisor(List<String> trace) {
            StaticMethodMatcherPointcut pc = new StaticMethodMatcherPointcut() {
                @Override
                public boolean matches(Method method, Class<?> targetClass) {
                    return method.getName().equals("run") && OrderedService.class.isAssignableFrom(targetClass);
                }
            };
            MethodInterceptor advice = inv -> {
                trace.add("other-before");
                try {
                    return inv.proceed();
                } finally {
                    trace.add("other-after");
                }
            };
            DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(pc, advice);
            advisor.setOrder(100);
            return advisor;
        }
    }

    static class ListPersistence implements LogRecordPersistenceService {
        final List<LogRecord> records = new ArrayList<>();

        @Override
        public void persist(LogRecord logRecord) {
            records.add(logRecord);
        }
    }

    public static class OrderedService {
        private final List<String> trace;

        OrderedService(List<String> trace) {
            this.trace = trace;
        }

        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "ORD", bizNo = "'1'")
        public void run() {
            trace.add("biz");
        }
    }

    record ItemDto(Long id, String name) {}

    public static class ItemRepo {
        final Map<Long, ItemDto> store = new ConcurrentHashMap<>();

        ItemRepo() {
            store.put(1L, new ItemDto(1L, "init"));
        }

        public ItemDto find(Long id) {
            return store.get(id);
        }

        public void save(ItemDto dto) {
            store.put(dto.id(), dto);
        }
    }

    @RequestMapping(path = "/base", method = RequestMethod.GET)
    public static abstract class BaseController {
        @RequestMapping("/base-get/{id}")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "BASE", bizNo = "#id")
        public String baseGet(@PathVariable("id") Long id) {
            return "base-" + id;
        }
    }

    @RestController
    @RequestMapping("/sub")
    public static class SubController extends BaseController {
        private final ItemRepo repo;

        public SubController(ItemRepo repo) {
            this.repo = repo;
        }

        @GetMapping("/req-param")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "PARAM", bizNo = "#name")
        public String reqParam(@RequestParam("name") String name) {
            return name;
        }

        @PutMapping("/void/{id}")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "ITEM",
                bizNo = "#id",
                before = "@itemRepo.find(#id)",
                after = "@itemRepo.find(#id)"
        )
        public void updateVoid(@PathVariable("id") Long id, @RequestParam("name") String name) {
            repo.save(new ItemDto(id, name));
        }

        @PutMapping("/fail/{id}")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "ITEM",
                bizNo = "#id",
                before = "@itemRepo.find(#id)",
                after = "@itemRepo.find(#id)"
        )
        public void updateFail(@PathVariable("id") Long id, @RequestParam("name") String name) {
            repo.save(new ItemDto(id, name));
            throw new IllegalStateException("fail after write");
        }
    }
}
