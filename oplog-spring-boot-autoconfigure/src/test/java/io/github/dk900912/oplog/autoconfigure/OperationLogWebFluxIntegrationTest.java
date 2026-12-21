package io.github.dk900912.oplog.autoconfigure;

import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.context.OperationLogDiffContext;
import io.github.dk900912.oplog.context.OperationLogSynchronizationManager;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperatorService;
import io.github.dk900912.oplog.support.diff.ChangeType;
import io.github.dk900912.oplog.support.diff.FieldDiff;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WebFlux container integration tests verifying:
 * <ul>
 *     <li>Auto-configuration and synchronous controller endpoints work cleanly on the reactive stack.</li>
 *     <li>Current unsupported boundary for reactive {@link Mono} return types is explicitly locked down.</li>
 * </ul>
 */
@SpringBootTest(
        classes = OperationLogWebFluxIntegrationTest.WebFluxTestApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK
)
@TestPropertySource(properties = {
        "spring.main.web-application-type=reactive",
        "spring.oplog.tenant=webflux-app"
})
class OperationLogWebFluxIntegrationTest {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private RecordingPersistence persistence;

    @Autowired
    private ReactiveVpcRepo repo;

    private WebTestClient webTestClient;

    @BeforeEach
    void setup() {
        webTestClient = WebTestClient.bindToApplicationContext(context).build();
        persistence.records.clear();
        repo.reset();
    }

    @AfterEach
    void tearDown() {
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
    }

    @Test
    void shouldSupportSynchronousCrudAndNestedAndExceptionEndpointsInWebFlux() {
        // 1. GET (FIND)
        webTestClient.get().uri("/reactive/vpcs/1")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.name").isEqualTo("wf-init");

        assertThat(persistence.records).hasSize(1);
        LogRecord findRec = persistence.records.get(0);
        assertThat(findRec.getTenant()).isEqualTo("webflux-app");
        assertThat(findRec.getOperatorId()).isEqualTo("wf-u1");
        assertThat(findRec.getRequestMapping()).isEqualTo("GET /reactive/vpcs/{id}");
        assertThat(findRec.isOperationResult()).isTrue();
        persistence.records.clear();

        // 2. POST (CREATE with deferred #result.id)
        webTestClient.post().uri("/reactive/vpcs")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"wf-created\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(2);

        assertThat(persistence.records).hasSize(1);
        LogRecord createRec = persistence.records.get(0);
        assertThat(createRec.getBizNo()).isEqualTo("2");
        assertThat(createRec.getRequestMapping()).isEqualTo("POST /reactive/vpcs");
        assertThat(createRec.getContentDiff()).extracting(FieldDiff::changeType).containsOnly(ChangeType.ADDED);
        persistence.records.clear();

        // 3. PUT (UPDATE with SpEL before/after)
        webTestClient.put().uri("/reactive/vpcs/1")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"wf-updated\"}")
                .exchange()
                .expectStatus().isOk();

        assertThat(persistence.records).hasSize(1);
        LogRecord updateRec = persistence.records.get(0);
        assertThat(updateRec.getRequestMapping()).isEqualTo("PUT /reactive/vpcs/{id}");
        assertThat(updateRec.getContentDiff()).hasSize(1);
        assertThat(updateRec.getContentDiff().get(0).before()).isEqualTo("wf-init");
        assertThat(updateRec.getContentDiff().get(0).after()).isEqualTo("wf-updated");
        persistence.records.clear();

        // 4. PUT (UPDATE via explicit OperationLogDiffContext)
        webTestClient.put().uri("/reactive/vpcs/1/context")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"wf-ctx\"}")
                .exchange()
                .expectStatus().isOk();

        assertThat(persistence.records).hasSize(1);
        assertThat(persistence.records.get(0).getContentDiff().get(0).before()).isEqualTo("ctx-old");
        assertThat(persistence.records.get(0).getContentDiff().get(0).after()).isEqualTo("wf-ctx");
        persistence.records.clear();

        // 5. Nested @OperationLog (Controller -> Service)
        webTestClient.post().uri("/reactive/vpcs/nested/1")
                .exchange()
                .expectStatus().isOk();

        assertThat(persistence.records).hasSize(2);
        assertThat(persistence.records.get(0).getOperationTarget()).isEqualTo("WF_INNER");
        assertThat(persistence.records.get(1).getOperationTarget()).isEqualTo("WF_OUTER");
        persistence.records.clear();

        // 6. DELETE (before only)
        webTestClient.delete().uri("/reactive/vpcs/2")
                .exchange()
                .expectStatus().isOk();

        assertThat(persistence.records).hasSize(1);
        assertThat(persistence.records.get(0).getRequestMapping()).isEqualTo("DELETE /reactive/vpcs/{id}");
        assertThat(persistence.records.get(0).getContentDiff()).extracting(FieldDiff::changeType)
                .containsOnly(ChangeType.REMOVED);
        persistence.records.clear();

        // 7. Synchronous exception inside WebFlux controller
        webTestClient.get().uri("/reactive/vpcs/1/boom")
                .exchange()
                .expectStatus().is5xxServerError();

        assertThat(persistence.records).hasSize(1);
        assertThat(persistence.records.get(0).isOperationResult()).isFalse();
        assertThat(persistence.records.get(0).getContentDiff()).isEmpty();
    }

    @Test
    void shouldDocumentCurrentUnsupportedBoundaryForReactiveMonoReturnTypes() {
        // Limitation 1: Mono.error(...) fires at subscription time, NOT during proceed(),
        // so operationResult is currently recorded as true at assembly time.
        webTestClient.get().uri("/reactive/vpcs/1/mono-error")
                .exchange()
                .expectStatus().is5xxServerError();

        assertThat(persistence.records).hasSize(1);
        LogRecord monoErrRec = persistence.records.get(0);
        assertThat(monoErrRec.getRequestMapping()).isEqualTo("GET /reactive/vpcs/{id}/mono-error");
        assertThat(monoErrRec.isOperationResult()).isTrue();
        persistence.records.clear();

        // Limitation 2: #result is the Mono wrapper rather than the emitted VpcDto,
        // so deferred #result.id evaluates to null.
        webTestClient.post().uri("/reactive/vpcs/mono-create")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"name\":\"mono-vpc\"}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.name").isEqualTo("mono-vpc");

        assertThat(persistence.records).hasSize(1);
        LogRecord monoCreateRec = persistence.records.get(0);
        assertThat(monoCreateRec.getBizNo()).isNull();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class WebFluxTestApp {
        @Bean
        OperatorService operatorService() {
            return () -> new Operator("wf-u1", "FluxUser");
        }

        @Bean
        RecordingPersistence logRecordPersistenceService() {
            return new RecordingPersistence();
        }

        @Bean
        ReactiveVpcRepo reactiveVpcRepo() {
            return new ReactiveVpcRepo();
        }

        @Bean
        InnerReactiveService innerReactiveService() {
            return new InnerReactiveService();
        }

        @Bean
        ReactiveVpcController reactiveVpcController(ReactiveVpcRepo repo, InnerReactiveService inner) {
            return new ReactiveVpcController(repo, inner);
        }
    }

    static class RecordingPersistence implements LogRecordPersistenceService {
        final List<LogRecord> records = new CopyOnWriteArrayList<>();

        @Override
        public void persist(LogRecord logRecord) {
            records.add(logRecord);
        }
    }

    record WfVpc(Long id, String name) {}

    record WfReq(String name) {}

    static class ReactiveVpcRepo {
        private final Map<Long, WfVpc> store = new ConcurrentHashMap<>();
        private final AtomicInteger seq = new AtomicInteger(1);

        ReactiveVpcRepo() {
            reset();
        }

        void reset() {
            store.clear();
            seq.set(1);
            store.put(1L, new WfVpc(1L, "wf-init"));
        }

        public WfVpc findById(Long id) {
            return store.get(id);
        }

        public WfVpc save(WfVpc vpc) {
            Long id = vpc.id() != null ? vpc.id() : (long) seq.incrementAndGet();
            WfVpc saved = new WfVpc(id, vpc.name());
            store.put(id, saved);
            return saved;
        }

        public void deleteById(Long id) {
            store.remove(id);
        }
    }

    static class InnerReactiveService {
        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "WF_INNER", bizNo = "#id")
        public void touch(Long id) {
            // synchronous nested call
        }
    }

    @RestController
    @RequestMapping("/reactive/vpcs")
    static class ReactiveVpcController {
        private final ReactiveVpcRepo repo;
        private final InnerReactiveService inner;

        ReactiveVpcController(ReactiveVpcRepo repo, InnerReactiveService inner) {
            this.repo = repo;
            this.inner = inner;
        }

        @GetMapping("/{id}")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "WF_VPC", bizNo = "#id")
        public WfVpc get(@PathVariable("id") Long id) {
            return repo.findById(id);
        }

        @PostMapping
        @OperationLog(bizCategory = BizCategory.CREATE, bizTarget = "WF_VPC", bizNo = "#result.id", after = "#result")
        public WfVpc create(@RequestBody WfReq req) {
            return repo.save(new WfVpc(null, req.name()));
        }

        @PutMapping("/{id}")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "WF_VPC",
                bizNo = "#id",
                before = "@reactiveVpcRepo.findById(#id)",
                after = "#result"
        )
        public WfVpc update(@PathVariable("id") Long id, @RequestBody WfReq req) {
            return repo.save(new WfVpc(id, req.name()));
        }

        @PutMapping("/{id}/context")
        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "WF_VPC", bizNo = "#id")
        public WfVpc updateContext(@PathVariable("id") Long id, @RequestBody WfReq req) {
            OperationLogDiffContext.putDiff(new WfVpc(id, "ctx-old"), new WfVpc(id, req.name()));
            return repo.save(new WfVpc(id, req.name()));
        }

        @PostMapping("/nested/{id}")
        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "WF_OUTER", bizNo = "#id")
        public String nested(@PathVariable("id") Long id) {
            inner.touch(id);
            return "ok";
        }

        @DeleteMapping("/{id}")
        @OperationLog(
                bizCategory = BizCategory.DELETE,
                bizTarget = "WF_VPC",
                bizNo = "#id",
                before = "@reactiveVpcRepo.findById(#id)"
        )
        public void delete(@PathVariable("id") Long id) {
            repo.deleteById(id);
        }

        @GetMapping("/{id}/boom")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "WF_VPC", bizNo = "#id")
        public WfVpc boom(@PathVariable("id") Long id) {
            throw new RuntimeException("sync webflux boom");
        }

        @GetMapping("/{id}/mono-error")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "WF_MONO", bizNo = "#id")
        public Mono<WfVpc> monoError(@PathVariable("id") Long id) {
            return Mono.error(new RuntimeException("reactive boom"));
        }

        @PostMapping("/mono-create")
        @OperationLog(bizCategory = BizCategory.CREATE, bizTarget = "WF_MONO", bizNo = "#result.id", after = "#result")
        public Mono<WfVpc> monoCreate(@RequestBody WfReq req) {
            return Mono.just(repo.save(new WfVpc(null, req.name())));
        }
    }
}
