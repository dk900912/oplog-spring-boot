package io.github.dk900912.oplog.autoconfigure;

import io.github.dk900912.oplog.annotation.DiffField;
import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.context.OperationLogDiffContext;
import io.github.dk900912.oplog.context.OperationLogSynchronizationManager;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.OperationLogInfo;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.service.LogRecordPersistenceService;
import io.github.dk900912.oplog.service.OperationResultAnalyzerService;
import io.github.dk900912.oplog.service.OperatorService;
import io.github.dk900912.oplog.support.diff.ChangeType;
import io.github.dk900912.oplog.support.diff.FieldDiff;
import io.github.dk900912.oplog.support.diff.MaskType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.framework.AopContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.WebApplicationContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = OperationLogControllerIntegrationTest.TestApp.class)
@TestPropertySource(properties = {
        "spring.oplog.tenant=cloud-network",
        "spring.oplog.advisor.order=50",
        "spring.oplog.diff.mode=NESTED_PATH",
        "spring.oplog.diff.ignore-fields=updatedAt"
})
class OperationLogControllerIntegrationTest {

    @Autowired
    private WebApplicationContext wac;

    @Autowired
    private CapturingPersistence persistence;

    @Autowired
    private VpcRepository vpcRepository;

    @Autowired
    private AuditCounter auditCounter;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(wac).build();
        persistence.reset();
        vpcRepository.reset();
        auditCounter.reset();
    }

    @AfterEach
    void tearDown() {
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
        persistence.failOnPersist.set(false);
    }

    @Test
    void shouldLogNormalCrudPatchAndResponseEntityControllerEndpoints() throws Exception {
        // 1. GET (FIND)
        mockMvc.perform(get("/api/v1/vpcs/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("vpc-init"));

        LogRecord findRecord = persistence.last();
        assertThat(findRecord.getTenant()).isEqualTo("cloud-network");
        assertThat(findRecord.getOperatorId()).isEqualTo("u-100");
        assertThat(findRecord.getOperatorName()).isEqualTo("Alice");
        assertThat(findRecord.getOperationCategory()).isEqualTo(BizCategory.FIND);
        assertThat(findRecord.getOperationTarget()).isEqualTo("VPC");
        assertThat(findRecord.getBizNo()).isEqualTo("1");
        assertThat(findRecord.getRequestMapping()).isEqualTo("GET /api/v1/vpcs/{id}");
        assertThat(findRecord.isOperationResult()).isTrue();
        assertThat(findRecord.getTargetExecutionTime()).isNotNull().isGreaterThanOrEqualTo(0L);
        assertThat(findRecord.getOperationTime()).isNotNull();
        assertThat(findRecord.getContentDiff()).isEmpty();
        assertThat(persistence.records).hasSize(1);
        persistence.reset();

        // 2. POST (CREATE with deferred #result.id)
        mockMvc.perform(post("/api/v1/vpcs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"vpc-created\",\"phone\":\"13800138000\",\"remark\":\"r1\",\"updatedAt\":\"t1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(2));

        LogRecord createRecord = persistence.last();
        assertThat(createRecord.getOperationCategory()).isEqualTo(BizCategory.CREATE);
        assertThat(createRecord.getBizNo()).isEqualTo("2");
        assertThat(createRecord.getRequestMapping()).isEqualTo("POST /api/v1/vpcs");
        assertThat(createRecord.getContentDiff()).extracting(FieldDiff::path)
                .containsExactly("name", "phone", "id", "remark");
        assertThat(createRecord.getContentDiff()).extracting(FieldDiff::changeType).containsOnly(ChangeType.ADDED);
        assertThat(createRecord.getContentDiff()).anyMatch(d -> d.path().equals("phone") && "138****8000".equals(d.after()));

        // 3. PUT (UPDATE with SpEL before/after + method-level ignoreFields + @DiffField order/mask)
        mockMvc.perform(put("/api/v1/vpcs/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"vpc-renamed\",\"phone\":\"13911112222\",\"remark\":\"ignored-remark\",\"updatedAt\":\"t2\"}"))
                .andExpect(status().isOk());

        LogRecord updateRecord = persistence.last();
        assertThat(updateRecord.getOperationCategory()).isEqualTo(BizCategory.UPDATE);
        assertThat(updateRecord.getRequestMapping()).isEqualTo("PUT /api/v1/vpcs/{id}");
        assertThat(updateRecord.getContentDiff()).extracting(FieldDiff::path)
                .containsExactly("name", "phone");
        assertThat(updateRecord.getContentDiffText())
                .isEqualTo("VPC名称由「vpc-init」修改为「vpc-renamed」；手机号由「138****0000」修改为「139****2222」");

        // 4. PATCH returning ResponseEntity<VpcEntity> (#result.body)
        mockMvc.perform(patch("/api/v1/vpcs/1?name=vpc-patched"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("vpc-patched"));

        LogRecord patchRecord = persistence.last();
        assertThat(patchRecord.getRequestMapping()).isEqualTo("PATCH /api/v1/vpcs/{id}");
        assertThat(patchRecord.getContentDiff()).extracting(FieldDiff::path).containsExactly("name");
        assertThat(patchRecord.getContentDiff().get(0).before()).isEqualTo("vpc-renamed");
        assertThat(patchRecord.getContentDiff().get(0).after()).isEqualTo("vpc-patched");

        // 5. DELETE (before only)
        mockMvc.perform(delete("/api/v1/vpcs/2"))
                .andExpect(status().isOk());

        LogRecord deleteRecord = persistence.last();
        assertThat(deleteRecord.getOperationCategory()).isEqualTo(BizCategory.DELETE);
        assertThat(deleteRecord.getBizNo()).isEqualTo("2");
        assertThat(deleteRecord.getRequestMapping()).isEqualTo("DELETE /api/v1/vpcs/{id}");
        assertThat(deleteRecord.getContentDiff()).extracting(FieldDiff::changeType).containsOnly(ChangeType.REMOVED);
    }

    @Test
    void shouldSupportExplicitContextOverrideIncludingExplicitNullBefore() throws Exception {
        mockMvc.perform(put("/api/v1/vpcs/1/context")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"via-ctx\",\"phone\":\"13800000000\",\"remark\":\"r\",\"updatedAt\":\"t\"}"))
                .andExpect(status().isOk());

        LogRecord record = persistence.last();
        assertThat(record.getContentDiff()).hasSize(1);
        assertThat(record.getContentDiff().get(0).before()).isEqualTo("manual-before");
        assertThat(record.getContentDiff().get(0).after()).isEqualTo("via-ctx");

        mockMvc.perform(put("/api/v1/vpcs/1/context-null-before")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"after-null\",\"phone\":\"13800000000\",\"remark\":\"r\",\"updatedAt\":\"t\"}"))
                .andExpect(status().isOk());

        LogRecord nullBeforeRecord = persistence.last();
        assertThat(nullBeforeRecord.getPreviousContent()).isNull();
        assertThat(nullBeforeRecord.getContentDiff()).extracting(FieldDiff::changeType).containsOnly(ChangeType.ADDED);
    }

    @Test
    void shouldIsolateThreeLevelNestedOperationLogCallsAndExactParentChain() throws Exception {
        mockMvc.perform(post("/api/v1/vpcs/nested/1?name=outer-new"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("outer-new"));

        assertThat(persistence.records).hasSize(3);
        LogRecord leaf = persistence.records.get(0);
        LogRecord middle = persistence.records.get(1);
        LogRecord outer = persistence.records.get(2);

        assertThat(leaf.getOperationTarget()).isEqualTo("LEAF");
        assertThat(leaf.getBizNo()).isEqualTo("leaf-1");
        assertThat(leaf.getContentDiff().get(0).before()).isEqualTo("leaf-old");
        assertThat(leaf.getContentDiff().get(0).after()).isEqualTo("leaf-new");

        assertThat(middle.getOperationTarget()).isEqualTo("MIDDLE");
        assertThat(middle.getBizNo()).isEqualTo("mid-1");
        assertThat(middle.getContentDiff().get(0).before()).isEqualTo("mid-old");
        assertThat(middle.getContentDiff().get(0).after()).isEqualTo("mid-new");

        assertThat(outer.getOperationTarget()).isEqualTo("VPC");
        assertThat(outer.getBizNo()).isEqualTo("1");
        assertThat(outer.getContentDiff().get(0).before()).isEqualTo("vpc-init");
        assertThat(outer.getContentDiff().get(0).after()).isEqualTo("outer-new");

        assertThat(auditCounter.parentChainTargets.get()).isEqualTo(List.of("LEAF", "MIDDLE", "VPC"));
    }

    @Test
    void shouldIsolateNestedSpelBeforeAfterAndInnerPersistenceFailure() throws Exception {
        mockMvc.perform(post("/api/v1/vpcs/nested-spel/1?name=outer-spel-new"))
                .andExpect(status().isOk());

        assertThat(persistence.records).hasSize(2);
        LogRecord inner = persistence.records.get(0);
        LogRecord outer = persistence.records.get(1);

        assertThat(inner.getOperationTarget()).isEqualTo("SPEL_INNER");
        assertThat(inner.getContentDiff().get(0).before()).isEqualTo("inner-before");
        assertThat(inner.getContentDiff().get(0).after()).isEqualTo("inner-after");

        assertThat(outer.getOperationTarget()).isEqualTo("VPC");
        assertThat(outer.getContentDiff().get(0).before()).isEqualTo("vpc-init");
        assertThat(outer.getContentDiff().get(0).after()).isEqualTo("outer-spel-new");

        // Inner persistence fails while outer succeeds cleanly
        persistence.reset();
        persistence.failTarget.set("MIDDLE");
        try {
            mockMvc.perform(post("/api/v1/vpcs/nested-outer-after-inner/1"))
                    .andExpect(status().isOk());
        } finally {
            persistence.failTarget.set(null);
        }
        assertThat(persistence.records).hasSize(1);
        assertThat(persistence.records.get(0).getOperationTarget()).isEqualTo("VPC");
        assertThat(persistence.records.get(0).getContentDiff().get(0).before()).isEqualTo("outer-b-safe");
        assertThat(persistence.records.get(0).getContentDiff().get(0).after()).isEqualTo("outer-a-safe");
    }

    @Test
    void shouldHandleNestedExceptionsBothWaysWithoutContextCorruption() throws Exception {
        // Case 1: inner throws, outer catches and succeeds
        mockMvc.perform(post("/api/v1/vpcs/nested-inner-fails/1"))
                .andExpect(status().isOk());

        assertThat(persistence.records).hasSize(2);
        LogRecord innerFail = persistence.records.get(0);
        LogRecord outerOk = persistence.records.get(1);
        assertThat(innerFail.getOperationTarget()).isEqualTo("MIDDLE");
        assertThat(innerFail.isOperationResult()).isFalse();
        assertThat(innerFail.getContentDiff()).isEmpty();
        assertThat(outerOk.getOperationTarget()).isEqualTo("VPC");
        assertThat(outerOk.isOperationResult()).isTrue();
        assertThat(outerOk.getContentDiff()).hasSize(1);
        assertThat(outerOk.getContentDiff().get(0).before()).isEqualTo("outer-before");
        assertThat(outerOk.getContentDiff().get(0).after()).isEqualTo("outer-after");

        // Case 2: inner succeeds with explicit context diff, outer throws afterwards
        persistence.reset();
        mockMvc.perform(post("/api/v1/vpcs/nested-outer-fails/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("outer failed"));

        assertThat(persistence.records).hasSize(2);
        LogRecord innerOk = persistence.records.get(0);
        LogRecord outerFail = persistence.records.get(1);
        assertThat(innerOk.getOperationTarget()).isEqualTo("MIDDLE");
        assertThat(innerOk.isOperationResult()).isTrue();
        assertThat(innerOk.getContentDiff().get(0).before()).isEqualTo("m-old");
        assertThat(innerOk.getContentDiff().get(0).after()).isEqualTo("m-new");
        assertThat(outerFail.getOperationTarget()).isEqualTo("VPC");
        assertThat(outerFail.isOperationResult()).isFalse();
        assertThat(outerFail.getPreviousContent()).isEqualTo(new SimpleSnap("outer-b"));
        assertThat(outerFail.getContentDiff()).isEmpty();
    }

    @Test
    void shouldDistinguishSelfInvocationFromCurrentProxyAndRestoreProxyFlag() throws Exception {
        mockMvc.perform(get("/api/v1/vpcs/self-invoke/1"))
                .andExpect(status().isOk());
        assertThat(persistence.records).hasSize(1);
        assertThat(persistence.records.get(0).getOperationTarget()).isEqualTo("SELF_OUTER");

        persistence.reset();
        Advised advised = (Advised) wac.getBean(VpcController.class);
        boolean previousExpose = advised.isExposeProxy();
        advised.setExposeProxy(true);
        try {
            mockMvc.perform(get("/api/v1/vpcs/proxy-invoke/1"))
                    .andExpect(status().isOk());
        } finally {
            advised.setExposeProxy(previousExpose);
        }
        assertThat(persistence.records).hasSize(2);
        assertThat(persistence.records.get(0).getOperationTarget()).isEqualTo("SELF_INNER");
        assertThat(persistence.records.get(1).getOperationTarget()).isEqualTo("PROXY_OUTER");
    }

    @Test
    void shouldHandleControllerExceptionsBusinessErrorsAndPersistenceFailures() throws Exception {
        // 1. Unchecked exception skips after & diff
        persistence.reset();
        auditCounter.reset();
        mockMvc.perform(put("/api/v1/vpcs/1/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("controller runtime boom"));

        assertThat(persistence.records).hasSize(1);
        LogRecord runtimeFail = persistence.last();
        assertThat(runtimeFail.isOperationResult()).isFalse();
        assertThat(runtimeFail.getPreviousContent()).isNotNull();
        assertThat(runtimeFail.getCurrentContent()).isNull();
        assertThat(runtimeFail.getContentDiff()).isEmpty();
        assertThat(auditCounter.afterCalls.get()).isZero();

        // 2. Checked exception propagates exact exception
        persistence.reset();
        auditCounter.reset();
        mockMvc.perform(put("/api/v1/vpcs/1/checked-boom"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("checked biz error"));

        assertThat(persistence.records).hasSize(1);
        LogRecord checkedFail = persistence.last();
        assertThat(checkedFail.isOperationResult()).isFalse();
        assertThat(checkedFail.getContentDiff()).isEmpty();
        assertThat(auditCounter.afterCalls.get()).isZero();

        // 3. No exception, but ApiResult(code=500) -> custom analyzer marks failed & skips after/diff
        persistence.reset();
        auditCounter.reset();
        mockMvc.perform(put("/api/v1/vpcs/1/biz-fail"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(500));

        assertThat(persistence.records).hasSize(1);
        LogRecord bizFail = persistence.last();
        assertThat(bizFail.isOperationResult()).isFalse();
        assertThat(bizFail.getContentDiff()).isEmpty();
        assertThat(auditCounter.afterCalls.get()).isZero();

        // 4. Persistence throws on success -> HTTP 200 still returned & persistence WAS attempted
        persistence.attempts.set(0);
        persistence.failOnPersist.set(true);
        try {
            mockMvc.perform(get("/api/v1/vpcs/1"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(1));
            assertThat(persistence.attempts.get()).isEqualTo(1);

            // 5. Persistence throws on business exception -> original business exception still wins!
            mockMvc.perform(put("/api/v1/vpcs/1/checked-boom"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("checked biz error"));
            assertThat(persistence.attempts.get()).isEqualTo(2);
        } finally {
            persistence.failOnPersist.set(false);
        }
    }

    @Test
    void shouldSurviveBrokenSpelExpressionsAndSupportDynamicBizTargetAndResultIdParam() throws Exception {
        mockMvc.perform(put("/api/v1/vpcs/1/broken-spel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("survived"));

        assertThat(auditCounter.beforeThrowCalls.get()).isEqualTo(1);
        assertThat(auditCounter.afterThrowCalls.get()).isEqualTo(1);
        LogRecord brokenRecord = persistence.last();
        assertThat(brokenRecord.getBizNo()).isEqualTo("1");
        assertThat(brokenRecord.getOperationTarget()).isEqualTo("VPC");
        assertThat(brokenRecord.isOperationResult()).isTrue();
        assertThat(brokenRecord.getPreviousContent()).isNull();
        assertThat(brokenRecord.getCurrentContent()).isNull();
        assertThat(brokenRecord.getContentDiff()).isEmpty();

        mockMvc.perform(get("/api/v1/vpcs/1/dynamic?targetType=NETWORK_VPC"))
                .andExpect(status().isOk());

        LogRecord dynamicRecord = persistence.last();
        assertThat(dynamicRecord.getOperationTarget()).isEqualTo("NETWORK_VPC");
        assertThat(dynamicRecord.getBizNo()).isEqualTo("#1 VPC");

        // Regression test: #resultId parameter must NOT be misclassified as #result even when throwing
        mockMvc.perform(get("/api/v1/vpcs/param-result-id/777"))
                .andExpect(status().isInternalServerError());
        assertThat(persistence.last().getBizNo()).isEqualTo("777");
        assertThat(persistence.last().isOperationResult()).isFalse();
    }

    @Test
    void shouldStayIsolatedAcrossConcurrentMockMvcRequests() throws Exception {
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                final long id = 100L + i;
                vpcRepository.save(new VpcEntity(id, "old-" + id, "13800138000", "r", "t0"));
                futures.add(pool.submit(() -> {
                    start.await();
                    mockMvc.perform(put("/api/v1/vpcs/" + id)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"name\":\"new-" + id + "\",\"phone\":\"13800138000\",\"remark\":\"r\",\"updatedAt\":\"t1\"}"))
                            .andExpect(status().isOk());
                    assertThat(OperationLogSynchronizationManager.getContext()).isNull();
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(persistence.records).hasSize(threads);
        Set<String> seenIds = new HashSet<>();
        for (LogRecord record : persistence.records) {
            String id = record.getBizNo();
            seenIds.add(id);
            assertThat(record.isOperationResult()).isTrue();
            assertThat(record.getContentDiff()).hasSize(1);
            assertThat(record.getContentDiff().get(0).before()).isEqualTo("old-" + id);
            assertThat(record.getContentDiff().get(0).after()).isEqualTo("new-" + id);
        }
        assertThat(seenIds).hasSize(threads);
    }

    // ---- Test Application & Fixtures ----

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApp {

        @Bean
        OperatorService operatorService() {
            return () -> new Operator("u-100", "Alice");
        }

        @Bean
        CapturingPersistence logRecordPersistenceService() {
            return new CapturingPersistence();
        }

        @Bean
        OperationResultAnalyzerService operationResultAnalyzerService() {
            return (throwable, result) -> {
                if (throwable != null) {
                    return false;
                }
                if (result instanceof ApiResult<?> api) {
                    return api.code() == 200;
                }
                return true;
            };
        }

        @Bean
        VpcRepository vpcRepository() {
            return new VpcRepository();
        }

        @Bean
        AuditCounter auditCounter() {
            return new AuditCounter();
        }

        @Bean
        LeafService leafService(AuditCounter counter) {
            return new LeafService(counter);
        }

        @Bean
        MiddleService middleService(LeafService leafService) {
            return new MiddleService(leafService);
        }

        @Bean
        BrokenBean brokenBean(AuditCounter counter) {
            return new BrokenBean(counter);
        }

        @Bean
        VpcController vpcController(VpcRepository repo, MiddleService middleService) {
            return new VpcController(repo, middleService);
        }

        @Bean
        GlobalAdvice globalAdvice() {
            return new GlobalAdvice();
        }
    }

    static class CheckedBizException extends Exception {
        CheckedBizException(String message) {
            super(message);
        }
    }

    @RestControllerAdvice
    static class GlobalAdvice {
        @ExceptionHandler(CheckedBizException.class)
        ResponseEntity<Map<String, String>> handleChecked(CheckedBizException ex) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", ex.getMessage()));
        }

        @ExceptionHandler(RuntimeException.class)
        ResponseEntity<Map<String, String>> handleRuntime(RuntimeException ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of("error", ex.getMessage()));
        }
    }

    static class CapturingPersistence implements LogRecordPersistenceService {
        final List<LogRecord> records = new CopyOnWriteArrayList<>();
        final AtomicBoolean failOnPersist = new AtomicBoolean(false);
        final AtomicReference<String> failTarget = new AtomicReference<>();
        final AtomicInteger attempts = new AtomicInteger();

        @Override
        public void persist(LogRecord logRecord) {
            attempts.incrementAndGet();
            if (failOnPersist.get() || logRecord.getOperationTarget().equals(failTarget.get())) {
                throw new RuntimeException("persistence down");
            }
            records.add(logRecord);
        }

        LogRecord last() {
            return records.get(records.size() - 1);
        }

        void reset() {
            records.clear();
            attempts.set(0);
            failOnPersist.set(false);
            failTarget.set(null);
        }
    }

    static class AuditCounter {
        final AtomicInteger afterCalls = new AtomicInteger();
        final AtomicInteger beforeThrowCalls = new AtomicInteger();
        final AtomicInteger afterThrowCalls = new AtomicInteger();
        final AtomicReference<List<String>> parentChainTargets = new AtomicReference<>(List.of());

        void reset() {
            afterCalls.set(0);
            beforeThrowCalls.set(0);
            afterThrowCalls.set(0);
            parentChainTargets.set(List.of());
        }
    }

    record ApiResult<T>(int code, T data) {}

    record SimpleSnap(String value) {}

    record VpcEntity(
            Long id,
            @DiffField(name = "VPC名称", order = 1) String name,
            @DiffField(name = "手机号", order = 2, mask = MaskType.PHONE) String phone,
            String remark,
            String updatedAt
    ) {}

    record VpcRequest(String name, String phone, String remark, String updatedAt) {}

    static class VpcRepository {
        private final Map<Long, VpcEntity> store = new ConcurrentHashMap<>();
        private final AtomicInteger seq = new AtomicInteger(1);

        VpcRepository() {
            reset();
        }

        void reset() {
            store.clear();
            seq.set(1);
            store.put(1L, new VpcEntity(1L, "vpc-init", "13800000000", "init-remark", "t0"));
        }

        public VpcEntity findById(Long id) {
            return store.get(id);
        }

        public VpcEntity save(VpcEntity entity) {
            Long id = entity.id() != null ? entity.id() : (long) seq.incrementAndGet();
            VpcEntity saved = new VpcEntity(id, entity.name(), entity.phone(), entity.remark(), entity.updatedAt());
            store.put(id, saved);
            return saved;
        }

        public void deleteById(Long id) {
            store.remove(id);
        }
    }

    static class BrokenBean {
        private final AuditCounter counter;

        BrokenBean(AuditCounter counter) {
            this.counter = counter;
        }

        public Object throwBefore() {
            counter.beforeThrowCalls.incrementAndGet();
            throw new RuntimeException("before boom");
        }

        public Object recordAfterAndReturn(Object val) {
            counter.afterCalls.incrementAndGet();
            return val;
        }

        public Object throwAfter() {
            counter.afterThrowCalls.incrementAndGet();
            throw new RuntimeException("after boom");
        }

        public SimpleSnap innerBefore() {
            return new SimpleSnap("inner-before");
        }
    }

    static class LeafService {
        private final AuditCounter counter;

        LeafService(AuditCounter counter) {
            this.counter = counter;
        }

        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "LEAF", bizNo = "'leaf-' + #id")
        public void doLeaf(Long id) {
            List<String> targets = new ArrayList<>();
            OperationLogContext ctx = OperationLogSynchronizationManager.getContext();
            while (ctx != null) {
                OperationLogInfo info = (OperationLogInfo) ctx.getAttribute(OperationLogContext.OPERATION_LOG_INFO);
                targets.add(info.getBizTarget());
                ctx = ctx.getParent();
            }
            counter.parentChainTargets.set(targets);
            OperationLogDiffContext.putDiff(new SimpleSnap("leaf-old"), new SimpleSnap("leaf-new"));
        }
    }

    static class MiddleService {
        private final LeafService leafService;

        MiddleService(LeafService leafService) {
            this.leafService = leafService;
        }

        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "MIDDLE", bizNo = "'mid-' + #id")
        public void doMiddle(Long id, boolean failInner) {
            OperationLogDiffContext.putBefore(new SimpleSnap("mid-old"));
            if (failInner) {
                throw new RuntimeException("middle exploded");
            }
            leafService.doLeaf(id);
            OperationLogDiffContext.putAfter(new SimpleSnap("mid-new"));
        }

        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "MIDDLE", bizNo = "'mid-ok-' + #id")
        public void doMiddleSucceed(Long id) {
            OperationLogDiffContext.putDiff(new SimpleSnap("m-old"), new SimpleSnap("m-new"));
        }

        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "SPEL_INNER",
                bizNo = "'spel-' + #id",
                before = "@brokenBean.innerBefore()",
                after = "#result"
        )
        public SimpleSnap doMiddleSpel(Long id) {
            return new SimpleSnap("inner-after");
        }
    }

    @RestController
    @RequestMapping("/api/v1/vpcs")
    static class VpcController {

        private final VpcRepository repo;
        private final MiddleService middleService;

        VpcController(VpcRepository repo, MiddleService middleService) {
            this.repo = repo;
            this.middleService = middleService;
        }

        @GetMapping("/{id}")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "VPC", bizNo = "#id")
        public VpcEntity get(@PathVariable("id") Long id) {
            return repo.findById(id);
        }

        @PostMapping
        @OperationLog(
                bizCategory = BizCategory.CREATE,
                bizTarget = "VPC",
                bizNo = "#result.id",
                after = "#result"
        )
        public VpcEntity create(@RequestBody VpcRequest req) {
            return repo.save(new VpcEntity(null, req.name(), req.phone(), req.remark(), req.updatedAt()));
        }

        @PutMapping("/{id}")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "#result",
                ignoreFields = {"remark"}
        )
        public VpcEntity update(@PathVariable("id") Long id, @RequestBody VpcRequest req) {
            return repo.save(new VpcEntity(id, req.name(), req.phone(), req.remark(), req.updatedAt()));
        }

        @PatchMapping("/{id}")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "#result.body"
        )
        public ResponseEntity<VpcEntity> patch(@PathVariable("id") Long id, @RequestParam("name") String name) {
            VpcEntity old = repo.findById(id);
            VpcEntity updated = repo.save(new VpcEntity(id, name, old.phone(), old.remark(), old.updatedAt()));
            return ResponseEntity.ok(updated);
        }

        @DeleteMapping("/{id}")
        @OperationLog(
                bizCategory = BizCategory.DELETE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)"
        )
        public void delete(@PathVariable("id") Long id) {
            repo.deleteById(id);
        }

        @PutMapping("/{id}/context")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "#result"
        )
        public VpcEntity updateViaContext(@PathVariable("id") Long id, @RequestBody VpcRequest req) {
            OperationLogDiffContext.putBefore(new SimpleSnap("manual-before"));
            OperationLogDiffContext.putAfter(new SimpleSnap(req.name()));
            return repo.save(new VpcEntity(id, req.name(), req.phone(), req.remark(), req.updatedAt()));
        }

        @PutMapping("/{id}/context-null-before")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "#result"
        )
        public VpcEntity updateNullBefore(@PathVariable("id") Long id, @RequestBody VpcRequest req) {
            OperationLogDiffContext.putBefore(null);
            return new VpcEntity(id, req.name(), req.phone(), req.remark(), req.updatedAt());
        }

        @PostMapping("/nested/{id}")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "#result"
        )
        public VpcEntity nested(@PathVariable("id") Long id, @RequestParam("name") String name) {
            middleService.doMiddle(id, false);
            VpcEntity old = repo.findById(id);
            return repo.save(new VpcEntity(id, name, old.phone(), old.remark(), old.updatedAt()));
        }

        @PostMapping("/nested-spel/{id}")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "#result"
        )
        public VpcEntity nestedSpel(@PathVariable("id") Long id, @RequestParam("name") String name) {
            middleService.doMiddleSpel(id);
            VpcEntity old = repo.findById(id);
            return repo.save(new VpcEntity(id, name, old.phone(), old.remark(), old.updatedAt()));
        }

        @PostMapping("/nested-outer-after-inner/{id}")
        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "VPC", bizNo = "#id")
        public String nestedOuterAfterInner(@PathVariable("id") Long id) {
            OperationLogDiffContext.putBefore(new SimpleSnap("outer-b-safe"));
            middleService.doMiddleSucceed(id);
            OperationLogDiffContext.putAfter(new SimpleSnap("outer-a-safe"));
            return "ok";
        }

        @PostMapping("/nested-inner-fails/{id}")
        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "VPC", bizNo = "#id")
        public String nestedInnerFails(@PathVariable("id") Long id) {
            OperationLogDiffContext.putBefore(new SimpleSnap("outer-before"));
            try {
                middleService.doMiddle(id, true);
            } catch (RuntimeException ignored) {
                // Caught intentionally
            }
            OperationLogDiffContext.putAfter(new SimpleSnap("outer-after"));
            return "recovered";
        }

        @PostMapping("/nested-outer-fails/{id}")
        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "VPC", bizNo = "#id", after = "#result")
        public String nestedOuterFails(@PathVariable("id") Long id) {
            OperationLogDiffContext.putBefore(new SimpleSnap("outer-b"));
            middleService.doMiddleSucceed(id);
            throw new RuntimeException("outer failed");
        }

        @GetMapping("/self-invoke/{id}")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "SELF_OUTER", bizNo = "#id")
        public String selfInvoke(@PathVariable("id") Long id) {
            return this.innerMethod(id);
        }

        @GetMapping("/proxy-invoke/{id}")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "PROXY_OUTER", bizNo = "#id")
        public String proxyInvoke(@PathVariable("id") Long id) {
            VpcController proxy = (VpcController) AopContext.currentProxy();
            return proxy.innerMethod(id);
        }

        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "SELF_INNER", bizNo = "#id")
        public String innerMethod(Long id) {
            return "inner-" + id;
        }

        @PutMapping("/{id}/boom")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "@brokenBean.recordAfterAndReturn(#result)"
        )
        public VpcEntity boom(@PathVariable("id") Long id) {
            throw new RuntimeException("controller runtime boom");
        }

        @PutMapping("/{id}/checked-boom")
        @OperationLog(bizCategory = BizCategory.UPDATE, bizTarget = "VPC", bizNo = "#id")
        public VpcEntity checkedBoom(@PathVariable("id") Long id) throws CheckedBizException {
            throw new CheckedBizException("checked biz error");
        }

        @PutMapping("/{id}/biz-fail")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@vpcRepository.findById(#id)",
                after = "@brokenBean.recordAfterAndReturn(#result)"
        )
        public ApiResult<String> bizFail(@PathVariable("id") Long id) {
            return new ApiResult<>(500, "biz failed");
        }

        @PutMapping("/{id}/broken-spel")
        @OperationLog(
                bizCategory = BizCategory.UPDATE,
                bizTarget = "VPC",
                bizNo = "#id",
                before = "@brokenBean.throwBefore()",
                after = "@brokenBean.throwAfter()"
        )
        public VpcEntity brokenSpel(@PathVariable("id") Long id) {
            return new VpcEntity(id, "survived", "13800138000", "r", "t");
        }

        @GetMapping("/{id}/dynamic")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "#targetType", bizNo = "#1 VPC")
        public String dynamic(@PathVariable("id") Long id, @RequestParam("targetType") String targetType) {
            return targetType + ":" + id;
        }

        @GetMapping("/param-result-id/{resultId}")
        @OperationLog(bizCategory = BizCategory.FIND, bizTarget = "VPC", bizNo = "#resultId")
        public String paramResultId(@PathVariable("resultId") Long resultId) {
            throw new RuntimeException("fail with resultId param");
        }
    }
}
