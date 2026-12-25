package io.github.dk900912.oplog.diff;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultDiffEngineEdgeCasesTest {

    private final DefaultDiffEngine engine = new DefaultDiffEngine();

    @Test
    void shouldHandleDisabledAndBothNullAndNullOptionsAndEmptyObjects() {
        assertThat(engine.diff(null, null)).isEmpty();
        assertThat(engine.diff("a", "b", DiffOptions.builder().enabled(false).build())).isEmpty();
        assertThat(engine.diff(new EmptyBean(), new EmptyBean())).isEmpty();
        assertThat(engine.diff(null, new EmptyBean())).isEmpty();
        assertThat(engine.diff(new EmptyBean(), null)).isEmpty();
        assertThat(engine.diff("a", "b", null)).hasSize(1);
    }

    @Test
    void shouldRespectMaxDepthBoundary() {
        DepthNode l5a = new DepthNode("leaf-old", null);
        DepthNode l4a = new DepthNode("n4", l5a);
        DepthNode l3a = new DepthNode("n3", l4a);
        DepthNode l2a = new DepthNode("n2", l3a);
        DepthNode l1a = new DepthNode("n1", l2a);

        DepthNode l5b = new DepthNode("leaf-new", null);
        DepthNode l4b = new DepthNode("n4", l5b);
        DepthNode l3b = new DepthNode("n3", l4b);
        DepthNode l2b = new DepthNode("n2", l3b);
        DepthNode l1b = new DepthNode("n1", l2b);

        List<FieldDiff> deep = engine.diff(l1a, l1b, DiffOptions.builder().maxDepth(5).build());
        assertThat(deep).hasSize(1);
        assertThat(deep.get(0).path()).isEqualTo("child.child.child.child.value");
        assertThat(deep.get(0).changeType()).isEqualTo(ChangeType.CHANGED);
        assertThat(deep.get(0).before()).isEqualTo("leaf-old");
        assertThat(deep.get(0).after()).isEqualTo("leaf-new");

        List<FieldDiff> shallow = engine.diff(l1a, l1b, DiffOptions.builder().maxDepth(2).build());
        assertThat(shallow).hasSize(1);
        assertThat(shallow.get(0).path()).isEqualTo("child.child");
        assertThat(shallow.get(0).changeType()).isEqualTo(ChangeType.CHANGED);
        assertThat(shallow.get(0).before()).isEqualTo(Map.of("value", "n3", "child", "DepthNode"));
        assertThat(shallow.get(0).after()).isEqualTo(Map.of("value", "n3", "child", "DepthNode"));
    }

    @Test
    void shouldHandleMutualCyclicReferencesAndStillReportScalarChanges() {
        ParentA a1 = new ParentA("p-old");
        ChildB b1 = new ChildB("c-old");
        a1.child = b1;
        b1.parent = a1;

        ParentA a2 = new ParentA("p-new");
        ChildB b2 = new ChildB("c-new");
        a2.child = b2;
        b2.parent = a2;

        List<FieldDiff> diffs = engine.diff(a1, a2, DiffOptions.builder().maxDepth(10).build());
        assertThat(diffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("name", "child.name");
    }

    @Test
    void shouldNotSkipSharedDagReferences() {
        SharedLeaf leafOld = new SharedLeaf("old");
        SharedLeaf leafNew = new SharedLeaf("new");
        DagHolder before = new DagHolder(leafOld, leafOld);
        DagHolder after = new DagHolder(leafNew, leafNew);

        List<FieldDiff> diffs = engine.diff(before, after);
        assertThat(diffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("left.value", "right.value");
    }

    @Test
    void shouldCoverAllMaskTypesAndNullValues() {
        assertThat(MaskType.NONE.mask("raw")).isEqualTo("raw");
        assertThat(MaskType.NONE.mask(null)).isNull();

        assertThat(MaskType.PASSWORD.mask("123456")).isEqualTo("***");
        assertThat(MaskType.PASSWORD.mask(null)).isNull();

        assertThat(MaskType.PHONE.mask("13800138000")).isEqualTo("138****8000");
        assertThat(MaskType.PHONE.mask("12345")).isEqualTo("1***5");
        assertThat(MaskType.PHONE.mask("1")).isEqualTo("***");
        assertThat(MaskType.PHONE.mask(null)).isNull();

        assertThat(MaskType.ID_CARD.mask("110101199001011234")).isEqualTo("1101**********1234");
        assertThat(MaskType.ID_CARD.mask("123456")).isEqualTo("12***56");
        assertThat(MaskType.ID_CARD.mask(null)).isNull();

        assertThat(MaskType.EMAIL.mask("alice@example.com")).isEqualTo("a***@example.com");
        assertThat(MaskType.EMAIL.mask("a@example.com")).isEqualTo("*@example.com");
        assertThat(MaskType.EMAIL.mask("invalid")).isEqualTo("i*****d");
        assertThat(MaskType.EMAIL.mask(null)).isNull();

        assertThat(MaskType.BANK_CARD.mask("6222021234567890")).isEqualTo("6222 **** **** 7890");
        assertThat(MaskType.BANK_CARD.mask("123456")).isEqualTo("12***56");
        assertThat(MaskType.BANK_CARD.mask(null)).isNull();
    }

    @Test
    void shouldMaskCollectionElementsAndNestedSingleSidePasswords() {
        PhoneListHolder before = new PhoneListHolder(List.of("13800138000"));
        PhoneListHolder after = new PhoneListHolder(List.of("13800138000", "13912345678"));
        List<FieldDiff> listDiffs = engine.diff(before, after);
        assertThat(listDiffs).hasSize(1);
        assertThat(listDiffs.get(0).changeType()).isEqualTo(ChangeType.ADDED);
        assertThat(listDiffs.get(0).after()).isEqualTo(List.of("139****5678"));

        NestedSecretHolder created = new NestedSecretHolder("ok", new SecretBox("super-secret"));
        List<FieldDiff> createDiffs = engine.diff(null, created);
        assertThat(createDiffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("secretBox.password");
            assertThat(d.changeType()).isEqualTo(ChangeType.ADDED);
            assertThat(d.after()).isEqualTo("***");
        });
    }

    @Test
    void shouldApplyCustomNamedMaskerWithPrecedenceAndFallback() {
        MaskerRegistry registry = MaskerRegistry.defaults()
                .register("api_token", v -> {
                    if (v == null) {
                        return null;
                    }
                    String s = String.valueOf(v);
                    return s.substring(0, 4) + "***";
                });
        DefaultDiffEngine customEngine = new DefaultDiffEngine(registry);

        CustomMaskHolder before = new CustomMaskHolder(
                "tok_oldsecret", "13800138000", "fallback_old", "plain_old", List.of("tok_a111"));
        CustomMaskHolder after = new CustomMaskHolder(
                "tok_newsecret", "13912345678", "fallback_new", "plain_new", List.of("tok_a111", "tok_b222"));

        List<FieldDiff> diffs = customEngine.diff(before, after);
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("token");
            assertThat(d.before()).isEqualTo("tok_***");
            assertThat(d.after()).isEqualTo("tok_***");
            assertThat(d.beforeText()).isEqualTo("tok_***");
            assertThat(d.afterText()).isEqualTo("tok_***");
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("overridePhone");
            assertThat(d.before()).isEqualTo("1380***");
            assertThat(d.after()).isEqualTo("1391***");
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("unknownWithMask");
            assertThat(d.before()).isEqualTo("***");
            assertThat(d.after()).isEqualTo("***");
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("unknownWithoutMask");
            assertThat(d.before()).isEqualTo("plain_old");
            assertThat(d.after()).isEqualTo("plain_new");
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("tokens");
            assertThat(d.changeType()).isEqualTo(ChangeType.ADDED);
            assertThat(d.after()).isEqualTo(List.of("tok_***"));
        });

        // Single-side diff also resolves custom maskName
        List<FieldDiff> created = customEngine.diff(null, after);
        assertThat(created).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("token");
            assertThat(d.after()).isEqualTo("tok_***");
        });

        // Keyed collection fallback sanitizes named maskers as well
        KeyedSecretHolder dupBefore = new KeyedSecretHolder(List.of(
                new KeyedSecretItem(1L, "tok_1111"), new KeyedSecretItem(1L, "tok_2222")));
        KeyedSecretHolder dupAfter = new KeyedSecretHolder(List.of(new KeyedSecretItem(1L, "tok_3333")));
        List<FieldDiff> fallbackDiffs = customEngine.diff(dupBefore, dupAfter);
        assertThat(fallbackDiffs).hasSize(1);
        assertThat(String.valueOf(fallbackDiffs.get(0).before())).doesNotContain("1111", "2222").contains("tok_***");
        assertThat(String.valueOf(fallbackDiffs.get(0).after())).doesNotContain("3333").contains("tok_***");
    }

    @Test
    void shouldRejectNullMaskerRegistryAndSupportReplacement() {
        assertThatThrownBy(() -> new DefaultDiffEngine(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> engine.setMaskerRegistry(null))
                .isInstanceOf(NullPointerException.class);

        DefaultDiffEngine replaceable = new DefaultDiffEngine();
        MaskerRegistry updated = MaskerRegistry.defaults().register("API_TOKEN", v -> "REDACTED");
        replaceable.setMaskerRegistry(updated);

        CustomMaskHolder before = new CustomMaskHolder("secret1", null, null, null, null);
        CustomMaskHolder after = new CustomMaskHolder("secret2", null, null, null, null);
        List<FieldDiff> diffs = replaceable.diff(before, after);
        assertThat(diffs).hasSize(1);
        assertThat(diffs.get(0).before()).isEqualTo("REDACTED");
        assertThat(diffs.get(0).after()).isEqualTo("REDACTED");
    }

    @Test
    void shouldHandleBigDecimalPrecisionSignsScientificNotationAndKeyFormatting() {
        DecimalHolder b1 = new DecimalHolder(new BigDecimal("0"), new BigDecimal("-1.0"), new BigDecimal("1E2"), null);
        DecimalHolder b2 = new DecimalHolder(new BigDecimal("0.000"), new BigDecimal("-1.00"), new BigDecimal("100.00"), BigDecimal.ZERO);

        List<FieldDiff> diffs = engine.diff(b1, b2);
        assertThat(diffs).hasSize(1);
        assertThat(diffs.get(0).path()).isEqualTo("d4");
        assertThat(diffs.get(0).changeType()).isEqualTo(ChangeType.ADDED);
        assertThat(diffs.get(0).after()).isEqualTo(BigDecimal.ZERO);

        // BigDecimal @DiffKey formats cleanly as "100" instead of "1E+2"
        PriceKeyedHolder p1 = new PriceKeyedHolder(List.of(new PriceItem(new BigDecimal("100.00"), "old")));
        PriceKeyedHolder p2 = new PriceKeyedHolder(List.of(new PriceItem(new BigDecimal("100"), "new")));
        List<FieldDiff> keyedDiffs = engine.diff(p1, p2);
        assertThat(keyedDiffs).hasSize(1);
        assertThat(keyedDiffs.get(0).path()).isEqualTo("items[price=100].label");
        assertThat(keyedDiffs.get(0).before()).isEqualTo("old");
        assertThat(keyedDiffs.get(0).after()).isEqualTo("new");
    }

    @Test
    void shouldHandleMapsMissingKeysSymmetricallyUnderBothTreatNullAsEmptyModes() {
        Map<String, Object> m1 = new LinkedHashMap<>();
        Map<String, Object> m2 = new LinkedHashMap<>();
        m2.put("emptyStr", "");
        m2.put("emptyList", List.of());
        m2.put("nullVal", null);

        // treatNullAsEmpty=true: missing vs empty string / empty list / null -> no diffs
        assertThat(engine.diff(m1, m2, DiffOptions.builder().treatNullAsEmpty(true).build())).isEmpty();

        // treatNullAsEmpty=false: missing vs null/""/[] -> all 3 reported as ADDED
        List<FieldDiff> strict = engine.diff(m1, m2, DiffOptions.builder().treatNullAsEmpty(false).build());
        assertThat(strict).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("emptyStr", "emptyList", "nullVal");
        assertThat(strict).extracting(FieldDiff::changeType).containsOnly(ChangeType.ADDED);

        // TOP_LEVEL map equality compares BigDecimal numerically and respects treatNullAsEmpty
        MapHolder mh1 = new MapHolder(Map.of("amount", new BigDecimal("10.0"), "note", ""));
        Map<String, Object> m2Nested = new LinkedHashMap<>();
        m2Nested.put("amount", new BigDecimal("10.00"));
        m2Nested.put("note", null);
        MapHolder mh2 = new MapHolder(m2Nested);
        assertThat(engine.diff(mh1, mh2, DiffOptions.builder().mode(DiffMode.TOP_LEVEL).treatNullAsEmpty(true).build())).isEmpty();

        // TOP_LEVEL POJO list equality compares structurally even without equals()
        PojoListHolder pl1 = new PojoListHolder(List.of(new DistrictBox("a", "b")));
        PojoListHolder pl2 = new PojoListHolder(List.of(new DistrictBox("a", "b")));
        assertThat(engine.diff(pl1, pl2, DiffOptions.builder().mode(DiffMode.TOP_LEVEL).build())).isEmpty();
    }

    @Test
    void shouldHandleSimpleCollectionDuplicatesAndNullElements() {
        List<String> oldTags = new ArrayList<>();
        oldTags.add("a");
        oldTags.add("a");
        oldTags.add("b");
        oldTags.add(null);

        List<String> newTags = new ArrayList<>();
        newTags.add("a");
        newTags.add("b");
        newTags.add("b");
        newTags.add(null);

        List<FieldDiff> diffs = engine.diff(new TagHolder(oldTags), new TagHolder(newTags));
        assertThat(diffs).hasSize(2);
        assertThat(diffs).extracting(FieldDiff::path).containsOnly("tags");
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.changeType()).isEqualTo(ChangeType.ADDED);
            assertThat(d.after()).isEqualTo(List.of("b"));
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.changeType()).isEqualTo(ChangeType.REMOVED);
            assertThat(d.before()).isEqualTo(List.of("a"));
        });
    }

    @Test
    void shouldFallbackWhenDiffKeyHasDuplicatesNullKeyOrHeterogeneousElements() {
        KeyedHolder beforeDup = new KeyedHolder(List.of(new KeyedItem(1L, "a"), new KeyedItem(1L, "b")));
        KeyedHolder afterDup = new KeyedHolder(List.of(new KeyedItem(1L, "c")));
        List<FieldDiff> dupDiffs = engine.diff(beforeDup, afterDup);
        assertThat(dupDiffs).hasSize(1);
        assertThat(dupDiffs.get(0).path()).isEqualTo("items");
        assertThat(dupDiffs.get(0).changeType()).isEqualTo(ChangeType.CHANGED);

        KeyedHolder beforeNull = new KeyedHolder(List.of(new KeyedItem(null, "a")));
        KeyedHolder afterNull = new KeyedHolder(List.of(new KeyedItem(null, "b")));
        List<FieldDiff> nullKeyDiffs = engine.diff(beforeNull, afterNull);
        assertThat(nullKeyDiffs).hasSize(1);
        assertThat(nullKeyDiffs.get(0).path()).isEqualTo("items");
        assertThat(nullKeyDiffs.get(0).changeType()).isEqualTo(ChangeType.CHANGED);

        // Heterogeneous List<Object> must not throw IllegalStateException/IllegalArgumentException
        MixedListHolder mixedBefore = new MixedListHolder(List.of(new KeyedItem(1L, "k1"), new PlainItem("p1")));
        MixedListHolder mixedAfter = new MixedListHolder(List.of(new KeyedItem(1L, "k2"), new PlainItem("p2")));
        List<FieldDiff> mixedDiffs = engine.diff(mixedBefore, mixedAfter);
        assertThat(mixedDiffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("items[0].name", "items[1].name");
    }

    @Test
    void shouldSupportDiffKeyOnRecordElementsAndFallbackByIndexWithoutKey() {
        RecordListHolder before = new RecordListHolder(
                List.of(new SubRecord(1L, "v1"), new SubRecord(2L, "v2")),
                List.of(new PlainItem("p1"), new PlainItem("p2"))
        );
        RecordListHolder after = new RecordListHolder(
                List.of(new SubRecord(2L, "v2"), new SubRecord(1L, "v1-new"), new SubRecord(3L, "v3")),
                List.of(new PlainItem("p1-new"), new PlainItem("p2"))
        );

        List<FieldDiff> diffs = engine.diff(before, after);
        assertThat(diffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder(
                        "records[id=1].label",
                        "records[id=3].id",
                        "records[id=3].label",
                        "plains[0].name"
                );
    }

    @Test
    void shouldTruncateLongStringsCollectionsAndMapsAndRespectExactBoundary() {
        String exact = "12345";
        String over = "123456";
        List<FieldDiff> strDiff = engine.diff(exact, over, DiffOptions.builder().maxStringLength(5).build());
        assertThat(strDiff.get(0).before()).isEqualTo("12345");
        assertThat(strDiff.get(0).after()).isEqualTo("12345...");

        List<String> bigList1 = List.of("1", "2", "3", "4");
        List<String> bigList2 = List.of("5", "6", "7", "8");
        List<FieldDiff> colDiff = engine.diff(
                new TagHolder(bigList1), new TagHolder(bigList2),
                DiffOptions.builder().maxCollectionSize(2).build());
        assertThat(colDiff).hasSize(2);
        FieldDiff addedDiff = colDiff.stream().filter(d -> d.changeType() == ChangeType.ADDED).findFirst().orElseThrow();
        FieldDiff removedDiff = colDiff.stream().filter(d -> d.changeType() == ChangeType.REMOVED).findFirst().orElseThrow();
        assertThat(addedDiff.after()).isEqualTo(List.of("5", "6", "...(2 more)"));
        assertThat(removedDiff.before()).isEqualTo(List.of("1", "2", "...(2 more)"));

        Map<String, String> m1 = new LinkedHashMap<>();
        Map<String, String> m2 = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            m1.put("k" + i, "v" + i);
            m2.put("k" + i, "x" + i);
        }
        List<FieldDiff> mapDiff = engine.diff(m1, m2, DiffOptions.builder().maxCollectionSize(3).build());
        assertThat(mapDiff).extracting(FieldDiff::path).containsExactly("k0", "k1", "k2");
    }

    @Test
    void shouldHandlePrimitiveArraysCrossTypeAndWhitespace() {
        ArrayHolder a1 = new ArrayHolder(new int[]{1, 2, 3}, new boolean[]{true, false}, "hello", "   ");
        ArrayHolder a2 = new ArrayHolder(new int[]{1, 2, 4}, new boolean[]{true, true}, 12345, null);

        List<FieldDiff> diffs = engine.diff(a1, a2, DiffOptions.builder().treatNullAsEmpty(true).build());
        assertThat(diffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("ints", "ints", "flags", "flags", "dynamicVal", "whitespace");
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("dynamicVal");
            assertThat(d.changeType()).isEqualTo(ChangeType.CHANGED);
            assertThat(d.before()).isEqualTo("hello");
            assertThat(d.after()).isEqualTo(12345);
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("whitespace");
            assertThat(d.changeType()).isEqualTo(ChangeType.REMOVED);
            assertThat(d.before()).isEqualTo("   ");
        });
    }

    @Test
    void shouldIgnoreByFullNestedPathAndSkipTransientAndStaticFields() {
        NestedIgnoreHolder before = new NestedIgnoreHolder("top-old", new DistrictBox("top-old", "d-old"));
        NestedIgnoreHolder after = new NestedIgnoreHolder("top-new", new DistrictBox("top-new", "d-new"));
        before.transientField = "t-before";
        after.transientField = "t-after";

        DiffOptions options = DiffOptions.builder().ignoreFields(Set.of("box.district")).build();
        List<FieldDiff> diffs = engine.diff(before, after, options);
        assertThat(diffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("district", "box.inner");

        // Single-side diff confirms static and transient fields are never emitted
        List<FieldDiff> createDiffs = engine.diff(null, after, options);
        assertThat(createDiffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("district", "box.inner");
    }

    @Test
    void shouldFormatAllDateTypesAndSurviveUnsupportedTemporalPattern() {
        TimeZone originalTz = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        try {
            Date d1 = new Date(1704067200000L); // 2024-01-01 UTC
            Calendar c1 = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            c1.setTime(d1);
            DateHolder before = new DateHolder(
                    LocalDate.of(2025, 1, 1),
                    LocalDateTime.of(2025, 1, 1, 8, 30, 0),
                    d1,
                    c1,
                    Instant.ofEpochSecond(1704067200L)
            );
            DateHolder after = new DateHolder(
                    LocalDate.of(2025, 1, 2),
                    LocalDateTime.of(2025, 1, 2, 9, 45, 0),
                    null,
                    null,
                    Instant.ofEpochSecond(1704153600L)
            );

            List<FieldDiff> diffs = engine.diff(before, after);
            assertThat(diffs).hasSize(5);
            assertThat(diffs.get(0).beforeText()).isEqualTo("2025-01-01");
            assertThat(diffs.get(0).afterText()).isEqualTo("2025-01-02");
            assertThat(diffs.get(1).beforeText()).isEqualTo("2025-01-01 08:30:00");
            assertThat(diffs.get(1).afterText()).isEqualTo("2025-01-02 09:45:00");
            assertThat(diffs.get(2).beforeText()).isEqualTo("2024-01-01");
            assertThat(diffs.get(2).afterText()).isNull();
            assertThat(diffs.get(3).beforeText()).isEqualTo("2024-01-01");
            assertThat(diffs.get(3).afterText()).isNull();
            // Unsupported Instant with yyyy-MM-dd pattern must NOT abort the whole diff
            assertThat(diffs.get(4).path()).isEqualTo("instant");
            assertThat(diffs.get(4).beforeText()).isNull();
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }

    @Test
    void shouldHandleBooleanIsGetterShadowedFieldsAndConcurrentColdStart() throws Exception {
        ChildShadow before = new ChildShadow("child-1", true);
        ChildShadow after = new ChildShadow("child-2", false);
        List<FieldDiff> diffs = engine.diff(before, after);
        assertThat(diffs).extracting(FieldDiff::path).containsExactlyInAnyOrder("value", "active");
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("value");
            assertThat(d.before()).isEqualTo("child-1");
            assertThat(d.after()).isEqualTo("child-2");
        });

        DefaultDiffEngine coldEngine = new DefaultDiffEngine();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<List<FieldDiff>>> futures = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                final int idx = i;
                futures.add(pool.submit(() -> coldEngine.diff(
                        new ChildShadow("a" + idx, true),
                        new ChildShadow("b" + idx, false))));
            }
            for (Future<List<FieldDiff>> f : futures) {
                assertThat(f.get()).hasSize(2);
            }
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void shouldSanitizeSensitiveAndIgnoredFieldsOnTopLevelAndMaxDepthTruncation() {
        MaskerRegistry registry = MaskerRegistry.defaults()
                .register("API_TOKEN", v -> {
                    if (v == null) {
                        return null;
                    }
                    String s = String.valueOf(v);
                    return s.startsWith("tok_") ? "tok_***" : "CUSTOM_" + s;
                });
        DefaultDiffEngine customEngine = new DefaultDiffEngine(registry);

        SensitiveDetail d1 = new SensitiveDetail("secret-1", "13800138000", "tok_alpha", "hidden-1", "public-1");
        SensitiveDetail d2 = new SensitiveDetail("secret-2", "13912345678", "tok_beta", "hidden-2", "public-2");
        Map<String, Object> m1 = new LinkedHashMap<>();
        m1.put("detail", d1);
        m1.put("dropMe", "raw-drop-1");
        Map<String, Object> m2 = new LinkedHashMap<>();
        m2.put("detail", d2);
        m2.put("dropMe", "raw-drop-2");

        ContainerHolder before = new ContainerHolder(d1, List.of(d1), m1, new SensitiveDetail[]{d1});
        ContainerHolder after = new ContainerHolder(d2, List.of(d2), m2, new SensitiveDetail[]{d2});

        DiffOptions topLevelOpts = DiffOptions.builder()
                .mode(DiffMode.TOP_LEVEL)
                .ignoreFields(Set.of("detailMap.dropMe"))
                .build();
        List<FieldDiff> topLevelDiffs = customEngine.diff(before, after, topLevelOpts);
        assertThat(topLevelDiffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder("detail", "detailList", "detailMap", "detailArray");

        for (FieldDiff d : topLevelDiffs) {
            String beforeStr = String.valueOf(d.before());
            String afterStr = String.valueOf(d.after());
            assertThat(beforeStr)
                    .doesNotContain("secret-1", "13800138000", "tok_alpha", "hidden-1", "raw-drop-1");
            assertThat(afterStr)
                    .doesNotContain("secret-2", "13912345678", "tok_beta", "hidden-2", "raw-drop-2");
        }
        FieldDiff pojoDiff = topLevelDiffs.stream().filter(d -> d.path().equals("detail")).findFirst().orElseThrow();
        assertThat(pojoDiff.before()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> pojoBefore = (Map<String, Object>) pojoDiff.before();
        assertThat(pojoBefore)
                .containsEntry("password", "***")
                .containsEntry("phone", "138****8000")
                .containsEntry("token", "tok_***")
                .containsEntry("label", "public-1")
                .doesNotContainKey("internalNote");

        FieldDiff mapDiff = topLevelDiffs.stream().filter(d -> d.path().equals("detailMap")).findFirst().orElseThrow();
        assertThat(mapDiff.before()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> mapBefore = (Map<String, Object>) mapDiff.before();
        assertThat(mapBefore).doesNotContainKey("dropMe");
        assertThat(String.valueOf(mapBefore.get("detail")))
                .contains("***", "138****8000", "tok_***", "public-1")
                .doesNotContain("secret-1", "13800138000", "tok_alpha", "hidden-1");

        // Deep maxDepth=2 truncation must also never leak secrets
        DepthSecretRoot r1 = new DepthSecretRoot(new DepthSecretMid(new SensitiveDetail("s-old", "13800138000", "tok_1", "ign-1", "l-1")));
        DepthSecretRoot r2 = new DepthSecretRoot(new DepthSecretMid(new SensitiveDetail("s-new", "13912345678", "tok_2", "ign-2", "l-2")));
        List<FieldDiff> depthDiffs = customEngine.diff(r1, r2, DiffOptions.builder().maxDepth(2).build());
        assertThat(depthDiffs).hasSize(1);
        assertThat(depthDiffs.get(0).path()).isEqualTo("mid.detail");
        assertThat(String.valueOf(depthDiffs.get(0).before()))
                .doesNotContain("s-old", "13800138000", "tok_1", "ign-1")
                .contains("***", "138****8000", "tok_***", "l-1");
        assertThat(String.valueOf(depthDiffs.get(0).after()))
                .doesNotContain("s-new", "13912345678", "tok_2", "ign-2")
                .contains("***", "139****5678", "tok_***", "l-2");

        // Depth-truncated Map holding SensitiveDetail must not leak secrets even at exact maxDepth boundary
        DepthSecretMapRoot mr1 = new DepthSecretMapRoot(new DepthSecretMapMid(Map.of("k", d1)));
        DepthSecretMapRoot mr2 = new DepthSecretMapRoot(new DepthSecretMapMid(Map.of("k", d2)));
        List<FieldDiff> depthMapDiffs = customEngine.diff(mr1, mr2, DiffOptions.builder().maxDepth(2).build());
        assertThat(depthMapDiffs).hasSize(1);
        assertThat(String.valueOf(depthMapDiffs.get(0).before()))
                .doesNotContain("secret-1", "13800138000", "tok_alpha", "hidden-1");
        assertThat(String.valueOf(depthMapDiffs.get(0).after()))
                .doesNotContain("secret-2", "13912345678", "tok_beta", "hidden-2");
    }

    @Test
    void shouldSanitizeSingleSideContainersAndArrays() {
        MaskerRegistry registry = MaskerRegistry.defaults()
                .register("API_TOKEN", v -> v == null ? null : "masked");
        DefaultDiffEngine customEngine = new DefaultDiffEngine(registry);

        SensitiveDetail d = new SensitiveDetail("top-secret", "13800138000", "tok_xyz", "ignored-secret", "ok");
        ContainerHolder entity = new ContainerHolder(d, List.of(d), Map.of("entry", d), new SensitiveDetail[]{d});

        List<FieldDiff> created = customEngine.diff(null, entity);
        for (FieldDiff diff : created) {
            assertThat(diff.changeType()).isEqualTo(ChangeType.ADDED);
            assertThat(String.valueOf(diff.after()))
                    .doesNotContain("top-secret", "13800138000", "tok_xyz", "ignored-secret");
        }
        assertThat(created).anySatisfy(diff -> {
            assertThat(diff.path()).isEqualTo("detailList");
            assertThat(diff.after()).isInstanceOf(List.class);
            assertThat(String.valueOf(diff.after())).contains("***", "138****8000", "masked", "ok");
        });
        assertThat(created).anySatisfy(diff -> {
            assertThat(diff.path()).isEqualTo("detailMap");
            assertThat(diff.after()).isInstanceOf(Map.class);
            assertThat(String.valueOf(diff.after())).contains("***", "138****8000", "masked", "ok");
        });
        assertThat(created).anySatisfy(diff -> {
            assertThat(diff.path()).isEqualTo("detailArray");
            assertThat(diff.after()).isInstanceOf(List.class);
            assertThat(String.valueOf(diff.after())).contains("***", "138****8000", "masked", "ok");
        });

        List<FieldDiff> removed = customEngine.diff(entity, null);
        for (FieldDiff diff : removed) {
            assertThat(diff.changeType()).isEqualTo(ChangeType.REMOVED);
            assertThat(String.valueOf(diff.before()))
                    .doesNotContain("top-secret", "13800138000", "tok_xyz", "ignored-secret");
        }

        // Direct single-side root list/map/array
        List<FieldDiff> rootListDiff = customEngine.diff(null, List.of(d));
        assertThat(rootListDiff).hasSize(1);
        assertThat(String.valueOf(rootListDiff.get(0).after()))
                .doesNotContain("top-secret", "13800138000", "tok_xyz", "ignored-secret")
                .contains("***", "138****8000", "masked", "ok");

        // Cyclic container on single-side must terminate safely
        ParentA cycleA = new ParentA("p");
        ChildB cycleB = new ChildB("c");
        cycleA.child = cycleB;
        cycleB.parent = cycleA;
        List<FieldDiff> cycleDiffs = customEngine.diff(null, new Object[]{cycleA});
        assertThat(cycleDiffs).hasSize(1);
        assertThat(cycleDiffs.get(0).after()).isInstanceOf(List.class);
    }

    @Test
    void shouldMaskAndTruncateArrayFieldWithoutMutatingOrExposingArray() {
        String[] rawPhones = {"13800138000", "13912345678", "13700001111"};
        DiffOptions options = DiffOptions.builder().maxCollectionSize(2).build();

        // Direct DiffValueSupport.sanitize check
        Object sanitized = DiffValueSupport.sanitize(rawPhones, MaskType.PHONE, options);
        assertThat(sanitized).isInstanceOf(List.class);
        assertThat(sanitized).isEqualTo(List.of("138****8000", "139****5678", "...(1 more)"));
        // Original array must remain completely unmodified
        assertThat(rawPhones).containsExactly("13800138000", "13912345678", "13700001111");

        // Through DefaultDiffEngine single-side diff (no double masking, no "...(1 more)" corruption)
        MaskerRegistry registry = MaskerRegistry.defaults()
                .register("WRAP", v -> "WRAP(" + v + ")");
        DefaultDiffEngine wrapEngine = new DefaultDiffEngine(registry);
        PhoneArrayHolder created = new PhoneArrayHolder(rawPhones, new String[]{"a1", "a2", "a3"});
        List<FieldDiff> diffs = wrapEngine.diff(null, created, options);
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("phones");
            assertThat(d.after()).isInstanceOf(List.class);
            assertThat(d.after()).isEqualTo(List.of("138****8000", "139****5678", "...(1 more)"));
            assertThat(d.afterText()).isEqualTo("[138****8000, 139****5678, ...(1 more)]");
        });
        assertThat(diffs).anySatisfy(d -> {
            assertThat(d.path()).isEqualTo("tokens");
            assertThat(d.after()).isEqualTo(List.of("WRAP(a1)", "WRAP(a2)", "...(1 more)"));
        });
        assertThat(rawPhones).containsExactly("13800138000", "13912345678", "13700001111");

        // Primitive array truncation
        Object sanitizedInts = DiffValueSupport.sanitize(new int[]{10, 20, 30}, MaskType.NONE, options);
        assertThat(sanitizedInts).isEqualTo(List.of(10, 20, "...(1 more)"));

        // TOP_LEVEL comparison on annotated array
        PhoneArrayHolder before = new PhoneArrayHolder(new String[]{"13800138000"}, null);
        PhoneArrayHolder after = new PhoneArrayHolder(rawPhones, null);
        List<FieldDiff> topLevelArrayDiff = wrapEngine.diff(before, after,
                DiffOptions.builder().mode(DiffMode.TOP_LEVEL).maxCollectionSize(2).build());
        assertThat(topLevelArrayDiff).hasSize(1);
        assertThat(topLevelArrayDiff.get(0).before()).isEqualTo(List.of("138****8000"));
        assertThat(topLevelArrayDiff.get(0).after()).isEqualTo(List.of("138****8000", "139****5678", "...(1 more)"));
    }

    @Test
    void shouldPreserveKeyedFallbackTruncationCountAndFullPathIgnore() {
        KeyedSecretItem i1 = new KeyedSecretItem(1L, "tok_1111");
        KeyedSecretItem i2 = new KeyedSecretItem(1L, "tok_2222");
        KeyedSecretItem i3 = new KeyedSecretItem(2L, "tok_3333");
        KeyedSecretHolder dupBefore = new KeyedSecretHolder(List.of(i1, i2, i3));
        KeyedSecretHolder dupAfter = new KeyedSecretHolder(List.of(i1));

        MaskerRegistry registry = MaskerRegistry.defaults().register("API_TOKEN", v -> "tok_***");
        DefaultDiffEngine customEngine = new DefaultDiffEngine(registry);

        DiffOptions options = DiffOptions.builder()
                .maxCollectionSize(2)
                .ignoreFields(Set.of("items[0].token"))
                .build();
        List<FieldDiff> diffs = customEngine.diff(dupBefore, dupAfter, options);
        assertThat(diffs).hasSize(1);
        @SuppressWarnings("unchecked")
        List<Object> beforeList = (List<Object>) diffs.get(0).before();
        assertThat(beforeList).hasSize(3);
        assertThat(beforeList.get(2)).isEqualTo("...(1 more)");
        @SuppressWarnings("unchecked")
        Map<String, Object> firstItem = (Map<String, Object>) beforeList.get(0);
        assertThat(firstItem).doesNotContainKey("token");
        assertThat(String.valueOf(beforeList.get(1))).contains("tok_***").doesNotContain("2222");
    }

    @Test
    void shouldUsePublicGettersWithoutFieldAccessAndSkipIgnoredFieldAccessibility() throws Exception {
        PublicGetterPojo before = new PublicGetterPojo("old-name", "ignored-1");
        PublicGetterPojo after = new PublicGetterPojo("new-name", "ignored-2");

        DiffClassMetadata metadata = DiffClassMetadata.introspect(PublicGetterPojo.class);
        assertThat(metadata.properties()).anyMatch(p ->
                p.name().equals("name") && !p.ignored() && p.getter() != null && p.field() == null);
        assertThat(metadata.properties()).anyMatch(p ->
                p.name().equals("ignoredSecret") && p.ignored() && p.field() == null && p.getter() == null);

        List<FieldDiff> diffs = engine.diff(before, after);
        assertThat(diffs).hasSize(1);
        assertThat(diffs.get(0).path()).isEqualTo("name");
        assertThat(diffs.get(0).before()).isEqualTo("old-name");
        assertThat(diffs.get(0).after()).isEqualTo("new-name");
        assertThat(before.getterCalls).isEqualTo(1);
        assertThat(after.getterCalls).isEqualTo(1);

        // Public record should also skip ignored component accessor resolution
        DiffClassMetadata recMeta = DiffClassMetadata.introspect(PublicSecretRecord.class);
        assertThat(recMeta.properties()).anyMatch(p ->
                p.name().equals("label") && !p.ignored() && p.getter() != null);
        assertThat(recMeta.properties()).anyMatch(p ->
                p.name().equals("secret") && p.ignored() && p.getter() == null && p.field() == null);

        // JDK class with private fields should never throw InaccessibleObjectException
        List<FieldDiff> jdkDiff = engine.diff(
                java.util.regex.Pattern.compile("a"),
                java.util.regex.Pattern.compile("b"));
        assertThat(jdkDiff).hasSize(1);
    }

    static class EmptyBean {}

    static class DepthNode {
        final String value;
        final DepthNode child;

        DepthNode(String value, DepthNode child) {
            this.value = value;
            this.child = child;
        }
    }

    static class ParentA {
        final String name;
        ChildB child;

        ParentA(String name) {
            this.name = name;
        }
    }

    static class ChildB {
        final String name;
        ParentA parent;

        ChildB(String name) {
            this.name = name;
        }
    }

    static class SharedLeaf {
        final String value;

        SharedLeaf(String value) {
            this.value = value;
        }
    }

    static class DagHolder {
        final SharedLeaf left;
        final SharedLeaf right;

        DagHolder(SharedLeaf left, SharedLeaf right) {
            this.left = left;
            this.right = right;
        }
    }

    record DecimalHolder(BigDecimal d1, BigDecimal d2, BigDecimal d3, BigDecimal d4) {}

    record TagHolder(List<String> tags) {}

    static class PhoneListHolder {
        @DiffField(mask = MaskType.PHONE)
        final List<String> phones;

        PhoneListHolder(List<String> phones) {
            this.phones = phones;
        }
    }

    static class SecretBox {
        @DiffField(mask = MaskType.PASSWORD)
        final String password;

        SecretBox(String password) {
            this.password = password;
        }
    }

    record NestedSecretHolder(String label, SecretBox secretBox) {}

    static class CustomMaskHolder {
        @DiffField(maskName = "  API_TOKEN ")
        final String token;
        @DiffField(mask = MaskType.PHONE, maskName = "api_token")
        final String overridePhone;
        @DiffField(mask = MaskType.PASSWORD, maskName = "DOES_NOT_EXIST")
        final String unknownWithMask;
        @DiffField(maskName = "DOES_NOT_EXIST")
        final String unknownWithoutMask;
        @DiffField(maskName = "API_TOKEN")
        final List<String> tokens;

        CustomMaskHolder(String token, String overridePhone, String unknownWithMask,
                         String unknownWithoutMask, List<String> tokens) {
            this.token = token;
            this.overridePhone = overridePhone;
            this.unknownWithMask = unknownWithMask;
            this.unknownWithoutMask = unknownWithoutMask;
            this.tokens = tokens;
        }
    }

    static class KeyedSecretItem {
        @DiffKey
        final Long id;
        @DiffField(maskName = "API_TOKEN")
        final String token;

        KeyedSecretItem(Long id, String token) {
            this.id = id;
            this.token = token;
        }
    }

    record KeyedSecretHolder(List<KeyedSecretItem> items) {}

    static class PriceItem {
        @DiffKey
        final BigDecimal price;
        final String label;

        PriceItem(BigDecimal price, String label) {
            this.price = price;
            this.label = label;
        }
    }

    record PriceKeyedHolder(List<PriceItem> items) {}

    record MapHolder(Map<String, Object> data) {}

    record PojoListHolder(List<DistrictBox> items) {}

    static class KeyedItem {
        @DiffKey
        final Long id;
        final String name;

        KeyedItem(Long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    record KeyedHolder(List<KeyedItem> items) {}

    record MixedListHolder(List<Object> items) {}

    record SubRecord(@DiffKey Long id, String label) {}

    record PlainItem(String name) {}

    record RecordListHolder(List<SubRecord> records, List<PlainItem> plains) {}

    static class ArrayHolder {
        final int[] ints;
        final boolean[] flags;
        final Object dynamicVal;
        final String whitespace;

        ArrayHolder(int[] ints, boolean[] flags, Object dynamicVal, String whitespace) {
            this.ints = ints;
            this.flags = flags;
            this.dynamicVal = dynamicVal;
            this.whitespace = whitespace;
        }
    }

    static class DistrictBox {
        final String inner;
        final String district;

        DistrictBox(String inner, String district) {
            this.inner = inner;
            this.district = district;
        }
    }

    static class NestedIgnoreHolder {
        static String staticField = "s1";
        transient String transientField = "t1";
        final String district;
        final DistrictBox box;

        NestedIgnoreHolder(String district, DistrictBox box) {
            this.district = district;
            this.box = box;
        }
    }

    static class DateHolder {
        @DiffField(dateFormat = "yyyy-MM-dd")
        final LocalDate localDate;
        @DiffField(dateFormat = "yyyy-MM-dd HH:mm:ss")
        final LocalDateTime localDateTime;
        @DiffField(dateFormat = "yyyy-MM-dd")
        final Date legacyDate;
        @DiffField(dateFormat = "yyyy-MM-dd")
        final Calendar calendar;
        @DiffField(dateFormat = "yyyy-MM-dd")
        final Instant instant;

        DateHolder(LocalDate localDate, LocalDateTime localDateTime, Date legacyDate, Calendar calendar, Instant instant) {
            this.localDate = localDate;
            this.localDateTime = localDateTime;
            this.legacyDate = legacyDate;
            this.calendar = calendar;
            this.instant = instant;
        }
    }

    static class BaseShadow {
        final String value = "base";
    }

    static class SensitiveDetail {
        @DiffField(mask = MaskType.PASSWORD)
        final String password;
        @DiffField(mask = MaskType.PHONE)
        final String phone;
        @DiffField(maskName = "API_TOKEN")
        final String token;
        @DiffIgnore
        final String internalNote;
        final String label;

        SensitiveDetail(String password, String phone, String token, String internalNote, String label) {
            this.password = password;
            this.phone = phone;
            this.token = token;
            this.internalNote = internalNote;
            this.label = label;
        }
    }

    record ContainerHolder(
            SensitiveDetail detail,
            List<SensitiveDetail> detailList,
            Map<String, Object> detailMap,
            SensitiveDetail[] detailArray
    ) {}

    record DepthSecretMid(SensitiveDetail detail) {}

    record DepthSecretRoot(DepthSecretMid mid) {}

    record DepthSecretMapMid(Map<String, SensitiveDetail> map) {}

    record DepthSecretMapRoot(DepthSecretMapMid mid) {}

    static class PhoneArrayHolder {
        @DiffField(mask = MaskType.PHONE)
        final String[] phones;
        @DiffField(maskName = "WRAP")
        final String[] tokens;

        PhoneArrayHolder(String[] phones, String[] tokens) {
            this.phones = phones;
            this.tokens = tokens;
        }
    }

    public static class PublicGetterPojo {
        private final String name;
        @DiffIgnore
        private final String ignoredSecret;
        transient int getterCalls;

        public PublicGetterPojo(String name, String ignoredSecret) {
            this.name = name;
            this.ignoredSecret = ignoredSecret;
        }

        public String getName() {
            getterCalls++;
            return name;
        }

        public String getIgnoredSecret() {
            return ignoredSecret;
        }
    }

    public record PublicSecretRecord(String label, @DiffIgnore String secret) {}

    static class ChildShadow extends BaseShadow {
        final String value;
        private final boolean active;

        ChildShadow(String value, boolean active) {
            this.value = value;
            this.active = active;
        }

        public boolean isActive() {
            return active;
        }
    }
}
