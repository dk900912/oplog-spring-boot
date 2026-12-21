package io.github.dk900912.oplog.support.diff;

import io.github.dk900912.oplog.annotation.DiffField;
import io.github.dk900912.oplog.annotation.DiffIgnore;
import io.github.dk900912.oplog.annotation.DiffKey;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultDiffEngineTest {

    private final DefaultDiffEngine engine = new DefaultDiffEngine();

    @Test
    void shouldCompareNestedObjectsWithAnnotationsAndOrdering() {
        Address a1 = new Address("Beijing", "Chaoyang");
        Address a2 = new Address("Shanghai", "Chaoyang");
        Vpc before = new Vpc(1L, "vpc-old", new BigDecimal("10.0"), "13800138000", "secret1",
                LocalDate.of(2026, 1, 1), "ignored-note", a1, List.of("a", "b"), List.of());
        Vpc after = new Vpc(1L, "vpc-new", new BigDecimal("10.00"), "13912345678", "secret2",
                LocalDate.of(2026, 1, 2), "changed-note", a2, List.of("b", "c"), List.of());

        List<FieldDiff> diffs = engine.diff(before, after, DiffOptions.defaults());

        // BigDecimal 10.0 vs 10.00 is ignored; @DiffIgnore note is ignored; order=1 name floats first, rest keep declaration order.
        assertThat(diffs).extracting(FieldDiff::path)
                .containsExactly("name", "phone", "password", "expireDate", "address.city", "tags", "tags");

        FieldDiff nameDiff = diffs.get(0);
        assertThat(nameDiff.displayName()).isEqualTo("VPC名称");
        assertThat(nameDiff.changeType()).isEqualTo(ChangeType.CHANGED);
        assertThat(nameDiff.before()).isEqualTo("vpc-old");
        assertThat(nameDiff.after()).isEqualTo("vpc-new");

        FieldDiff phoneDiff = diffs.get(1);
        assertThat(phoneDiff.before()).isEqualTo("138****8000");
        assertThat(phoneDiff.after()).isEqualTo("139****5678");

        FieldDiff pwdDiff = diffs.get(2);
        assertThat(pwdDiff.before()).isEqualTo("***");
        assertThat(pwdDiff.after()).isEqualTo("***");

        FieldDiff dateDiff = diffs.get(3);
        assertThat(dateDiff.beforeText()).isEqualTo("2026-01-01");
        assertThat(dateDiff.afterText()).isEqualTo("2026-01-02");

        FieldDiff tagsAdded = diffs.get(5);
        assertThat(tagsAdded.changeType()).isEqualTo(ChangeType.ADDED);
        assertThat(tagsAdded.after()).isEqualTo(List.of("c"));

        FieldDiff tagsRemoved = diffs.get(6);
        assertThat(tagsRemoved.changeType()).isEqualTo(ChangeType.REMOVED);
        assertThat(tagsRemoved.before()).isEqualTo(List.of("a"));
    }

    @Test
    void shouldSupportTopLevelModeWithoutRecursing() {
        Address a1 = new Address("Beijing", "Chaoyang");
        Address a2 = new Address("Shanghai", "Chaoyang");
        Vpc before = new Vpc(1L, "vpc", BigDecimal.ONE, null, null, null, null, a1, null, null);
        Vpc after = new Vpc(1L, "vpc", BigDecimal.ONE, null, null, null, null, a2, null, null);

        DiffOptions options = DiffOptions.builder().mode(DiffMode.TOP_LEVEL).build();
        List<FieldDiff> diffs = engine.diff(before, after, options);

        assertThat(diffs).hasSize(1);
        assertThat(diffs.get(0).path()).isEqualTo("address");
        assertThat(diffs.get(0).before()).isSameAs(a1);
        assertThat(diffs.get(0).after()).isSameAs(a2);
    }

    @Test
    void shouldMatchCollectionElementsByDiffKey() {
        Subnet s1Old = new Subnet(101L, "10.0.1.0/24");
        Subnet s2Old = new Subnet(102L, "10.0.2.0/24");
        Subnet s1New = new Subnet(101L, "10.0.10.0/24");
        Subnet s3New = new Subnet(103L, "10.0.3.0/24");

        Vpc before = new Vpc(1L, "vpc", null, null, null, null, null, null, List.of(), List.of(s1Old, s2Old));
        Vpc after = new Vpc(1L, "vpc", null, null, null, null, null, null, List.of(), List.of(s3New, s1New));

        List<FieldDiff> diffs = engine.diff(before, after);

        assertThat(diffs).extracting(FieldDiff::path)
                .containsExactlyInAnyOrder(
                        "subnets[id=101].cidr",
                        "subnets[id=102].id",
                        "subnets[id=102].cidr",
                        "subnets[id=103].id",
                        "subnets[id=103].cidr"
                );
        assertThat(diffs).anyMatch(d -> d.path().equals("subnets[id=101].cidr")
                && d.changeType() == ChangeType.CHANGED
                && "10.0.1.0/24".equals(d.before())
                && "10.0.10.0/24".equals(d.after()));
        assertThat(diffs).anyMatch(d -> d.path().equals("subnets[id=102].cidr") && d.changeType() == ChangeType.REMOVED);
        assertThat(diffs).anyMatch(d -> d.path().equals("subnets[id=103].cidr") && d.changeType() == ChangeType.ADDED);
    }

    @Test
    void shouldHandleJava17RecordsAndSingleSideNull() {
        VpcRecord before = new VpcRecord(10L, "old-name", "internal-secret");
        VpcRecord after = new VpcRecord(10L, "new-name", "internal-secret");

        List<FieldDiff> updateDiff = engine.diff(before, after);
        assertThat(updateDiff).hasSize(1);
        assertThat(updateDiff.get(0).path()).isEqualTo("name");
        assertThat(updateDiff.get(0).displayName()).isEqualTo("名称");

        List<FieldDiff> createDiff = engine.diff(null, after);
        assertThat(createDiff).extracting(FieldDiff::changeType).containsOnly(ChangeType.ADDED);
        assertThat(createDiff).extracting(FieldDiff::path).containsExactly("id", "name");

        List<FieldDiff> deleteDiff = engine.diff(before, null);
        assertThat(deleteDiff).extracting(FieldDiff::changeType).containsOnly(ChangeType.REMOVED);
        assertThat(deleteDiff).extracting(FieldDiff::path).containsExactly("id", "name");
    }

    @Test
    void shouldTreatNullAsEmptyAndShortCircuitSameReference() {
        Vpc a = new Vpc(1L, "", null, null, null, null, null, null, List.of(), null);
        Vpc b = new Vpc(1L, null, null, null, null, null, null, null, null, List.of());

        assertThat(engine.diff(a, b, DiffOptions.builder().treatNullAsEmpty(true).build())).isEmpty();
        assertThat(engine.diff(a, a)).isEmpty();
        assertThat(engine.diff(a, b, DiffOptions.builder().treatNullAsEmpty(false).build()))
                .extracting(FieldDiff::path)
                .contains("name", "tags", "subnets");
    }

    @Test
    void shouldGuardAgainstCyclicReferencesAndSupportMaps() {
        Node n1 = new Node("A");
        Node n2 = new Node("A");
        n1.self = n1;
        n2.self = n2;
        assertThat(engine.diff(n1, n2)).isEmpty();

        Map<String, Object> m1 = new LinkedHashMap<>();
        m1.put("k1", "v1");
        m1.put("k2", "old");
        Map<String, Object> m2 = new LinkedHashMap<>();
        m2.put("k2", "new");
        m2.put("k3", "added");

        List<FieldDiff> mapDiffs = engine.diff(m1, m2);
        assertThat(mapDiffs).extracting(FieldDiff::path).containsExactlyInAnyOrder("k1", "k2", "k3");
    }

    @Test
    void shouldIgnoreGlobalFieldsAndTruncateLongStrings() {
        String longA = "a".repeat(20);
        String longB = "b".repeat(20);
        Vpc before = new Vpc(1L, longA, null, null, null, null, null, null, null, null);
        Vpc after = new Vpc(2L, longB, null, null, null, null, null, null, null, null);

        DiffOptions options = DiffOptions.builder()
                .ignoreFields(Set.of("id"))
                .maxStringLength(5)
                .build();

        List<FieldDiff> diffs = engine.diff(before, after, options);
        assertThat(diffs).hasSize(1);
        assertThat(diffs.get(0).path()).isEqualTo("name");
        assertThat(diffs.get(0).before()).isEqualTo("aaaaa...");
        assertThat(diffs.get(0).after()).isEqualTo("bbbbb...");
    }

    @Test
    void shouldIncludeInheritedFieldsAndArrays() {
        ChildEntity before = new ChildEntity("base-1", new String[]{"x", "y"});
        ChildEntity after = new ChildEntity("base-2", new String[]{"y", "z"});

        List<FieldDiff> diffs = engine.diff(before, after);
        assertThat(diffs).extracting(FieldDiff::path).containsExactly("baseField", "items", "items");
    }

    static class Address {
        final String city;
        final String district;

        Address(String city, String district) {
            this.city = city;
            this.district = district;
        }
    }

    static class Subnet {
        @DiffKey
        final Long id;
        final String cidr;

        Subnet(Long id, String cidr) {
            this.id = id;
            this.cidr = cidr;
        }
    }

    static class Vpc {
        final Long id;
        @DiffField(name = "VPC名称", order = 1)
        final String name;
        final BigDecimal bandwidth;
        @DiffField(name = "手机号", mask = MaskType.PHONE)
        final String phone;
        @DiffField(name = "密码", mask = MaskType.PASSWORD)
        final String password;
        @DiffField(name = "到期日期", dateFormat = "yyyy-MM-dd")
        final LocalDate expireDate;
        @DiffIgnore
        final String note;
        final Address address;
        final List<String> tags;
        final List<Subnet> subnets;

        Vpc(Long id, String name, BigDecimal bandwidth, String phone, String password,
            LocalDate expireDate, String note, Address address, List<String> tags, List<Subnet> subnets) {
            this.id = id;
            this.name = name;
            this.bandwidth = bandwidth;
            this.phone = phone;
            this.password = password;
            this.expireDate = expireDate;
            this.note = note;
            this.address = address;
            this.tags = tags;
            this.subnets = subnets;
        }
    }

    record VpcRecord(Long id, @DiffField(name = "名称") String name, @DiffIgnore String secret) {}

    static class Node {
        final String label;
        Node self;

        Node(String label) {
            this.label = label;
        }
    }

    static class BaseEntity {
        final String baseField;

        BaseEntity(String baseField) {
            this.baseField = baseField;
        }
    }

    static class ChildEntity extends BaseEntity {
        final String[] items;

        ChildEntity(String baseField, String[] items) {
            super(baseField);
            this.items = items;
        }
    }
}
