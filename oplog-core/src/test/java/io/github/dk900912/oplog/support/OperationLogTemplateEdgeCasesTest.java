package io.github.dk900912.oplog.support;

import io.github.dk900912.oplog.annotation.OperationLog;
import io.github.dk900912.oplog.context.OperationLogContext;
import io.github.dk900912.oplog.context.OperationLogContextSupport;
import io.github.dk900912.oplog.context.OperationLogDiffContext;
import io.github.dk900912.oplog.context.OperationLogSynchronizationManager;
import io.github.dk900912.oplog.model.BizCategory;
import io.github.dk900912.oplog.model.LogRecord;
import io.github.dk900912.oplog.model.OperationLogInfo;
import io.github.dk900912.oplog.model.Operator;
import io.github.dk900912.oplog.diff.ChangeType;
import io.github.dk900912.oplog.diff.DefaultDiffEngine;
import io.github.dk900912.oplog.diff.DefaultTextDiffFormatter;
import io.github.dk900912.oplog.diff.DiffMode;
import io.github.dk900912.oplog.diff.DiffOptions;
import io.github.dk900912.oplog.diff.DiffSpec;
import io.github.dk900912.oplog.diff.FieldDiff;
import io.github.dk900912.oplog.parser.OperationLogSpelParser;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import java.io.IOException;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OperationLogTemplateEdgeCasesTest {

    @AfterEach
    void cleanup() {
        while (OperationLogSynchronizationManager.getContext() != null) {
            OperationLogSynchronizationManager.clear();
        }
    }

    @Test
    void shouldRejectNullAndUnsupportedCallbackAndCleanContext() {
        OperationLogTemplate template = new OperationLogTemplate("tenant");
        assertThatThrownBy(() -> template.execute(null))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> template.execute(ctx -> "x"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Unsupported OperationLogCallback");
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
    }

    @Test
    void shouldHandleContextLifecycleAndOmitSnapshotsInToString() {
        // Clear on empty thread local is safe
        assertThat(OperationLogSynchronizationManager.clear()).isNull();

        // Safe no-op outside any context
        OperationLogDiffContext.putBefore("before");
        OperationLogDiffContext.putAfter("after");
        OperationLogDiffContext.putDiff("b", "a");
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();

        OperationLogContextSupport root = new OperationLogContextSupport(null);
        root.setAttribute(OperationLogContext.PREVIOUS_CONTENT, "HUGE_BEFORE_SECRET");
        root.setAttribute(OperationLogContext.CURRENT_CONTENT, "HUGE_AFTER_SECRET");
        root.setAttribute(OperationLogContext.HAS_CURRENT_CONTENT, Boolean.TRUE);
        String text = root.toString();
        assertThat(text).doesNotContain(
                "HUGE_BEFORE_SECRET",
                "HUGE_AFTER_SECRET",
                OperationLogContext.PREVIOUS_CONTENT,
                OperationLogContext.CURRENT_CONTENT,
                OperationLogContext.HAS_CURRENT_CONTENT
        );

        OperationLogContextSupport child = new OperationLogContextSupport(root);
        OperationLogSynchronizationManager.register(root);
        assertThat(OperationLogSynchronizationManager.register(child)).isSameAs(root);
        assertThat(OperationLogSynchronizationManager.clear()).isSameAs(child);
        assertThat(OperationLogSynchronizationManager.getContext()).isSameAs(root);
        assertThat(OperationLogSynchronizationManager.register(null)).isSameAs(root);
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
    }

    @Test
    void shouldHandleDiffOptionsAndLogRecordNullSafetyAndFormatterFallbacks() {
        DiffOptions normalized = new DiffOptions(true, null, false, null, 0, -1, 0);
        assertThat(normalized.mode()).isEqualTo(DiffMode.NESTED_PATH);
        assertThat(normalized.ignoreFields()).isEmpty();
        assertThat(normalized.maxDepth()).isEqualTo(DiffOptions.DEFAULT_MAX_DEPTH);
        assertThat(normalized.maxStringLength()).isEqualTo(DiffOptions.DEFAULT_MAX_STRING_LENGTH);
        assertThat(normalized.maxCollectionSize()).isEqualTo(DiffOptions.DEFAULT_MAX_COLLECTION_SIZE);
        assertThat(normalized.mergeIgnoreFields(null)).isSameAs(normalized);
        assertThat(normalized.mergeIgnoreFields(Set.of("a")).ignoreFields()).containsExactly("a");

        LogRecord rec = LogRecord.builder().withContentDiff(null).build();
        assertThat(rec.getContentDiff()).isEmpty();
        rec.setContentDiff(null);
        assertThat(rec.getContentDiff()).isEmpty();

        DefaultTextDiffFormatter formatter = new DefaultTextDiffFormatter();
        assertThat(formatter.format(List.of(
                new FieldDiff("f", "f", null, ChangeType.CHANGED, null, null, null, null)
        ))).isEqualTo("f由「空」修改为「空」");
        assertThat(formatter.format(List.of(
                new FieldDiff("f", "f", "标签", ChangeType.CHANGED, "rawB", "rawA", "展示旧", "展示新")
        ))).isEqualTo("标签由「展示旧」修改为「展示新」");
    }

    @Test
    void shouldHandleCallbackIgnoreFieldsDuplicatesNullsAndSuppressSnapshotsWhenDiffDisabled() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = new OperationLogTemplate("t");
        template.setOperatorService(() -> new Operator("u", "U"));
        template.setLogRecordPersistenceService(records::add);

        // Duplicate & null ignoreFields must not throw
        template.execute(SimpleOperationLogCallback.<Item, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("ITEM")
                .bizNo(1L)
                .before(() -> new Item(1L, "old"))
                .after(() -> new Item(2L, "new"))
                .ignoreFields("name", "name", null, "")
                .action(() -> new Item(2L, "new"))
                .build());

        assertThat(records).hasSize(1);
        assertThat(records.get(0).getContentDiff()).extracting(FieldDiff::path).containsExactly("id");

        // diff.enabled=false must suppress explicit putBefore/putAfter snapshots too
        template.setDiffOptions(DiffOptions.builder().enabled(false).build());
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("ITEM")
                .bizNo(2L)
                .action(() -> {
                    OperationLogDiffContext.putDiff(new Item(1L, "old"), new Item(2L, "new"));
                    return "ok";
                })
                .build());

        assertThat(records).hasSize(2);
        assertThat(records.get(1).getPreviousContent()).isNull();
        assertThat(records.get(1).getCurrentContent()).isNull();
        assertThat(records.get(1).getContentDiff()).isEmpty();

        // diff.enabled=false must also suppress custom OperationLogCallbackHandler snapshot hooks
        AtomicInteger beforeCalls = new AtomicInteger();
        AtomicInteger afterCalls = new AtomicInteger();
        template.addCallbackHandler(new OperationLogCallbackHandler() {
            @Override
            public boolean supports(OperationLogCallback<?, ?> callback) {
                return callback instanceof SnapshotCallback;
            }

            @Override
            public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
                return new OperationLogInfo(BizCategory.UPDATE, "ITEM", "3", null, DiffSpec.empty());
            }

            @Override
            public boolean hasBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
                beforeCalls.incrementAndGet();
                return true;
            }

            @Override
            public Object resolveBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
                beforeCalls.incrementAndGet();
                return new Item(3L, "old");
            }

            @Override
            public Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                        Object result, boolean succeeded) {
                afterCalls.incrementAndGet();
                return new Item(3L, "new");
            }
        });
        template.execute(new SnapshotCallback());
        assertThat(beforeCalls.get()).isZero();
        assertThat(afterCalls.get()).isZero();
        assertThat(records).hasSize(3);
        assertThat(records.get(2).getPreviousContent()).isNull();
        assertThat(records.get(2).getCurrentContent()).isNull();
        assertThat(records.get(2).getContentDiff()).isEmpty();
    }

    @Test
    void shouldIsolateCustomCallbackHandlerSnapshotFailuresAndRejectNullInfo() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = new OperationLogTemplate("t");
        template.setOperatorService(() -> new Operator("u", "U"));
        template.setLogRecordPersistenceService(records::add);

        template.addCallbackHandler(new OperationLogCallbackHandler() {
            @Override
            public boolean supports(OperationLogCallback<?, ?> callback) {
                return callback instanceof SnapshotCallback;
            }

            @Override
            public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
                return new OperationLogInfo(BizCategory.UPDATE, "ITEM", "10", null, DiffSpec.empty());
            }

            @Override
            public boolean hasBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
                return true;
            }

            @Override
            public Object resolveBefore(OperationLogCallback<?, ?> callback, OperationLogInfo info) {
                throw new RuntimeException("custom before failed");
            }

            @Override
            public Object resolveAfter(OperationLogCallback<?, ?> callback, OperationLogInfo info,
                                        Object result, boolean succeeded) {
                throw new RuntimeException("custom after failed");
            }
        });

        String result = template.execute(new SnapshotCallback());
        assertThat(result).isEqualTo("done");
        assertThat(records).hasSize(1);
        assertThat(records.get(0).isOperationResult()).isTrue();
        assertThat(records.get(0).getContentDiff()).isEmpty();

        template.setCallbackHandlers(List.of(new OperationLogCallbackHandler() {
            @Override
            public boolean supports(OperationLogCallback<?, ?> callback) {
                return callback instanceof SnapshotCallback;
            }

            @Override
            public OperationLogInfo resolveInfo(OperationLogCallback<?, ?> callback, OperationLogContext context) {
                return null;
            }
        }));
        assertThatThrownBy(() -> template.execute(new SnapshotCallback()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("returned null OperationLogInfo");
        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
    }

    @Test
    void shouldIsolateDiffEngineFormatterSupplierAndNullOperatorFailures() {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = new OperationLogTemplate("t");
        template.setOperatorService(() -> null);
        template.setLogRecordPersistenceService(records::add);
        template.setDiffEngine((b, a, opts) -> {
            throw new RuntimeException("diff exploded");
        });

        String res1 = template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo(1L)
                .before(() -> {
                    throw new RuntimeException("before exploded");
                })
                .after(r -> {
                    throw new RuntimeException("after exploded");
                })
                .action(() -> "ok-1")
                .build());
        assertThat(res1).isEqualTo("ok-1");
        assertThat(records).hasSize(1);
        assertThat(records.get(0).getOperatorId()).isNull();
        assertThat(records.get(0).getContentDiff()).isEmpty();

        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo(2L)
                .before(() -> new Item(2L, "old"))
                .after(r -> new Item(2L, "new"))
                .action(() -> "ok-2")
                .build());
        assertThat(records).hasSize(2);
        assertThat(records.get(1).getContentDiff()).isEmpty();

        template.setDiffEngine(new DefaultDiffEngine());
        template.setDiffFormatter(diffs -> {
            throw new RuntimeException("format exploded");
        });
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo(3L)
                .before(() -> new Item(3L, "old"))
                .after(r -> new Item(3L, "new"))
                .action(() -> "ok-3")
                .build());
        assertThat(records).hasSize(3);
        assertThat(records.get(2).getContentDiff()).hasSize(1);
        assertThat(records.get(2).getContentDiffText()).isEmpty();
    }

    @Test
    void shouldRespectResultAnalyzerAndDiffOnFailureFlag() {
        List<LogRecord> records = new ArrayList<>();
        AtomicInteger afterCalls = new AtomicInteger();
        OperationLogTemplate template = new OperationLogTemplate("t");
        template.setOperatorService(() -> new Operator("u", "U"));
        template.setLogRecordPersistenceService(records::add);
        template.setOperationResultAnalyzerService((throwable, result) -> throwable == null && !"FAIL".equals(result));

        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo(1L)
                .before(() -> new Item(1L, "old"))
                .after(r -> {
                    afterCalls.incrementAndGet();
                    return new Item(1L, "new");
                })
                .action(() -> "FAIL")
                .build());

        assertThat(afterCalls.get()).isZero();
        assertThat(records.get(0).isOperationResult()).isFalse();
        assertThat(records.get(0).getContentDiff()).isEmpty();

        template.setDiffOnFailure(true);
        template.execute(SimpleOperationLogCallback.<String, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("VPC")
                .bizNo(2L)
                .before(() -> new Item(2L, "old"))
                .after(r -> {
                    afterCalls.incrementAndGet();
                    return new Item(2L, "new");
                })
                .action(() -> "FAIL")
                .build());

        assertThat(afterCalls.get()).isEqualTo(1);
        assertThat(records.get(1).isOperationResult()).isFalse();
        assertThat(records.get(1).getContentDiff()).hasSize(1);
    }

    @Test
    void shouldPropagateCheckedExceptionAndSkipDeferredBizNoOnCreateFailure() throws Exception {
        List<LogRecord> records = new ArrayList<>();
        OperationLogTemplate template = new OperationLogTemplate("t");
        template.setOperatorService(() -> new Operator("u", "U"));
        template.setLogRecordPersistenceService(records::add);

        assertThatThrownBy(() -> template.execute(SimpleOperationLogCallback.<String, IOException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("FILE")
                .bizNo("f1")
                .action(() -> {
                    throw new IOException("disk full");
                })
                .build()))
                .isInstanceOf(IOException.class)
                .hasMessage("disk full");

        Method createMethod = CreateService.class.getDeclaredMethod("create", String.class);
        MethodInvocation inv = new MethodInvocation() {
            @Override
            public Method getMethod() {
                return createMethod;
            }

            @Override
            public Object[] getArguments() {
                return new Object[]{"bad"};
            }

            @Override
            public Object proceed() {
                throw new IllegalStateException("create failed");
            }

            @Override
            public Object getThis() {
                return new CreateService();
            }

            @Override
            public AccessibleObject getStaticPart() {
                return createMethod;
            }
        };

        assertThatThrownBy(() -> template.execute(new MethodInvocationOperationLogCallback<Object, Throwable>(inv) {
            @Override
            public Object doWithOperationLog(OperationLogContext context) throws Throwable {
                return inv.proceed();
            }
        })).isInstanceOf(IllegalStateException.class);

        assertThat(records).hasSize(2);
        assertThat(records.get(0).isOperationResult()).isFalse();
        assertThat(records.get(0).getBizNo()).isEqualTo("f1");

        LogRecord createRecord = records.get(1);
        assertThat(createRecord.isOperationResult()).isFalse();
        assertThat(createRecord.getBizNo()).isNull();
        assertThat(createRecord.getContentDiff()).isEmpty();
    }

    @Test
    void shouldRemainIsolatedUnderHighConcurrency() throws Exception {
        List<LogRecord> records = new CopyOnWriteArrayList<>();
        OperationLogTemplate template = new OperationLogTemplate("concurrent");
        template.setOperatorService(() -> new Operator("u", "User"));
        template.setLogRecordPersistenceService(records::add);

        int threads = 16;
        int iterationsPerThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                final int threadId = t;
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    for (int i = 0; i < iterationsPerThread; i++) {
                        String id = threadId + "-" + i;
                        template.execute(SimpleOperationLogCallback.<Item, RuntimeException>builder()
                                .bizCategory(BizCategory.UPDATE)
                                .bizTarget("ITEM")
                                .bizNo(id)
                                .before(() -> new Item(1L, "old-" + id))
                                .after(r -> r)
                                .action(() -> new Item(1L, "new-" + id))
                                .build());
                        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
                    }
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(records).hasSize(threads * iterationsPerThread);
        for (LogRecord record : records) {
            String id = record.getBizNo();
            List<FieldDiff> diffs = record.getContentDiff();
            assertThat(diffs).hasSize(1);
            assertThat(diffs.get(0).before()).isEqualTo("old-" + id);
            assertThat(diffs.get(0).after()).isEqualTo("new-" + id);
        }
        assertThat(records).allMatch(LogRecord::isOperationResult);
    }

    @Test
    void shouldUseConsistentConfigSnapshotPerExecutionUnderConcurrentMutation() throws Exception {
        List<LogRecord> initialSink = new CopyOnWriteArrayList<>();
        List<LogRecord> updatedSink = new CopyOnWriteArrayList<>();
        OperationLogTemplate template = new OperationLogTemplate("snapshot");
        template.setOperatorService(() -> new Operator("op-initial", "Initial"));
        template.setLogRecordPersistenceService(initialSink::add);

        // 1. Deterministic mid-flight mutation must not tear the in-flight execution
        template.execute(SimpleOperationLogCallback.<Item, RuntimeException>builder()
                .bizCategory(BizCategory.UPDATE)
                .bizTarget("ITEM")
                .bizNo("mid-flight")
                .before(() -> new Item(1L, "old"))
                .after(r -> r)
                .action(() -> {
                    template.setOperatorService(() -> new Operator("op-updated", "Updated"));
                    template.setLogRecordPersistenceService(updatedSink::add);
                    template.setDiffOptions(DiffOptions.builder().enabled(false).build());
                    template.setDiffEngine((b, a, opts) -> {
                        throw new AssertionError("in-flight execution should not observe mutated diffEngine");
                    });
                    return new Item(1L, "new");
                })
                .build());

        assertThat(initialSink).hasSize(1);
        assertThat(updatedSink).isEmpty();
        assertThat(initialSink.get(0).getOperatorId()).isEqualTo("op-initial");
        assertThat(initialSink.get(0).getContentDiff()).hasSize(1);

        // 2. Concurrent execution + live config updates remain consistent with no errors
        List<LogRecord> sinkA = new CopyOnWriteArrayList<>();
        List<LogRecord> sinkB = new CopyOnWriteArrayList<>();
        OperationLogTemplate concurrent = new OperationLogTemplate("live-update");
        DefaultListableBeanFactory bf = new DefaultListableBeanFactory();
        concurrent.setBeanFactory(bf);
        concurrent.setOperatorService(() -> new Operator("uA", "A"));
        concurrent.setLogRecordPersistenceService(sinkA::add);

        int workerThreads = 8;
        int iterations = 30;
        ExecutorService pool = Executors.newFixedThreadPool(workerThreads + 1);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            futures.add(pool.submit(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                for (int i = 0; i < iterations * 2; i++) {
                    boolean toggle = (i % 2 == 0);
                    concurrent.setOperatorService(() -> new Operator(toggle ? "uA" : "uB", toggle ? "A" : "B"));
                    concurrent.setLogRecordPersistenceService(toggle ? sinkA::add : sinkB::add);
                    concurrent.setDiffOptions(DiffOptions.builder().enabled(toggle).build());
                    concurrent.setDiffOnFailure(!toggle);
                    concurrent.setDiffEngine(new DefaultDiffEngine());
                    concurrent.setDiffFormatter(new DefaultTextDiffFormatter());
                    concurrent.setSpelParser(new OperationLogSpelParser());
                }
            }));
            for (int t = 0; t < workerThreads; t++) {
                final int threadId = t;
                futures.add(pool.submit(() -> {
                    try {
                        start.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    for (int i = 0; i < iterations; i++) {
                        String id = threadId + "-" + i;
                        concurrent.execute(SimpleOperationLogCallback.<Item, RuntimeException>builder()
                                .bizCategory(BizCategory.UPDATE)
                                .bizTarget("ITEM")
                                .bizNo(id)
                                .before(() -> new Item(1L, "old-" + id))
                                .after(r -> r)
                                .action(() -> new Item(1L, "new-" + id))
                                .build());
                        assertThat(OperationLogSynchronizationManager.getContext()).isNull();
                    }
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }

        List<LogRecord> allRecords = new ArrayList<>(sinkA.size() + sinkB.size());
        allRecords.addAll(sinkA);
        allRecords.addAll(sinkB);
        assertThat(allRecords).hasSize(workerThreads * iterations);
        assertThat(allRecords).allMatch(LogRecord::isOperationResult);
        for (LogRecord record : allRecords) {
            if (!record.getContentDiff().isEmpty()) {
                assertThat(record.getContentDiffText()).isNotBlank();
                assertThat(record.getPreviousContent()).isNotNull();
                assertThat(record.getCurrentContent()).isNotNull();
            }
        }
    }

    record Item(Long id, String name) {}

    static class SnapshotCallback implements OperationLogCallback<String, RuntimeException> {
        @Override
        public String doWithOperationLog(OperationLogContext context) {
            return "done";
        }
    }

    static class CreateService {
        @OperationLog(bizCategory = BizCategory.CREATE, bizTarget = "ITEM", bizNo = "#result.id", after = "#result")
        public Item create(String name) {
            return new Item(1L, name);
        }
    }
}
