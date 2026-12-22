package io.github.dk900912.oplog.diff;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MaskerRegistryTest {

    @Test
    void shouldPreRegisterAllBuiltInMaskTypes() {
        MaskerRegistry registry = new MaskerRegistry();
        Map<String, ValueMasker> snapshot = registry.asMap();

        assertThat(snapshot).containsOnlyKeys("NONE", "PASSWORD", "PHONE", "ID_CARD", "EMAIL", "BANK_CARD");
        for (MaskType type : MaskType.values()) {
            assertThat(registry.resolve(type.name())).isSameAs(type);
            assertThat(registry.resolveOrNone("  " + type.name().toLowerCase() + " ")).isSameAs(type);
        }
    }

    @Test
    void shouldReturnIndependentInstancesFromDefaults() {
        MaskerRegistry first = MaskerRegistry.defaults();
        MaskerRegistry second = MaskerRegistry.defaults();

        first.register("custom", v -> "MASKED");

        assertThat(first.resolve("CUSTOM")).isNotNull();
        assertThat(second.resolve("CUSTOM")).isNull();
    }

    @Test
    void shouldNormalizeNamesAndSupportOverwrite() {
        MaskerRegistry registry = new MaskerRegistry();
        ValueMasker first = v -> "first";
        ValueMasker second = v -> "second";

        assertThat(registry.register("  token_id  ", first)).isSameAs(registry);
        assertThat(registry.resolve("TOKEN_ID")).isSameAs(first);
        assertThat(registry.resolve(" token_id ")).isSameAs(first);

        registry.register("Token_Id", second);
        assertThat(registry.resolve("token_id").mask("raw")).isEqualTo("second");
    }

    @Test
    void shouldRejectBlankNamesAndNullMasker() {
        MaskerRegistry registry = new MaskerRegistry();
        ValueMasker masker = v -> "***";

        assertThatThrownBy(() -> registry.register(null, masker))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registry.register("", masker))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registry.register("   ", masker))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> registry.register("VALID", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void shouldHandleMissingAndBlankLookups() {
        MaskerRegistry registry = new MaskerRegistry();

        assertThat(registry.resolve(null)).isNull();
        assertThat(registry.resolve("")).isNull();
        assertThat(registry.resolve("   ")).isNull();
        assertThat(registry.resolve("UNKNOWN")).isNull();

        assertThat(registry.resolveOrNone(null)).isSameAs(MaskType.NONE);
        assertThat(registry.resolveOrNone("   ")).isSameAs(MaskType.NONE);
        assertThat(registry.resolveOrNone("UNKNOWN")).isSameAs(MaskType.NONE);
    }

    @Test
    void shouldReturnUnmodifiableSnapshot() {
        MaskerRegistry registry = new MaskerRegistry();
        Map<String, ValueMasker> snapshot = registry.asMap();

        assertThatThrownBy(() -> snapshot.put("EXTRA", v -> "x"))
                .isInstanceOf(UnsupportedOperationException.class);

        registry.register("EXTRA", v -> "x");
        assertThat(snapshot).doesNotContainKey("EXTRA");
        assertThat(registry.asMap()).containsKey("EXTRA");
    }

    @Test
    void shouldFailClosedWhenCustomMaskerThrowsWithoutDroppingSiblingDiffs() {
        MaskerRegistry registry = MaskerRegistry.defaults()
                .register("BROKEN", v -> {
                    throw new IllegalStateException("boom");
                });
        DefaultDiffEngine engine = new DefaultDiffEngine(registry);

        record Sample(@DiffField(maskName = "BROKEN") String secret, String label) {}

        var diffs = engine.diff(new Sample("raw-old", "before"), new Sample("raw-new", "after"));
        assertThat(diffs).hasSize(2);
        assertThat(diffs.get(0).fieldName()).isEqualTo("secret");
        assertThat(diffs.get(0).before()).isEqualTo("***");
        assertThat(diffs.get(0).after()).isEqualTo("***");
        assertThat(diffs.get(1).fieldName()).isEqualTo("label");
        assertThat(diffs.get(1).before()).isEqualTo("before");
        assertThat(diffs.get(1).after()).isEqualTo("after");
    }
}
