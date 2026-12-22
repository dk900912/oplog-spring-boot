package io.github.dk900912.oplog.diff;

import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry mapping case-insensitive masker names to {@link ValueMasker} strategies.
 * <p>
 * Every new instance is pre-populated with all built-in {@link MaskType} constants keyed by their
 * uppercase enum name ({@code NONE}, {@code PASSWORD}, {@code PHONE}, {@code ID_CARD}, {@code EMAIL},
 * {@code BANK_CARD}). Names are normalized by trimming and converting to uppercase using
 * {@link Locale#ROOT}.
 *
 * @author dukui
 */
public class MaskerRegistry {

    private final ConcurrentHashMap<String, ValueMasker> maskers = new ConcurrentHashMap<>();

    /**
     * Creates a new registry pre-registered with all built-in {@link MaskType} strategies.
     */
    public MaskerRegistry() {
        for (MaskType type : MaskType.values()) {
            maskers.put(type.name().toUpperCase(Locale.ROOT), type);
        }
    }

    /**
     * Returns a new {@link MaskerRegistry} instance populated with the built-in maskers.
     * <p>
     * Each invocation returns an independent mutable instance rather than a shared global singleton.
     *
     * @return a fresh registry with built-in maskers registered
     */
    public static MaskerRegistry defaults() {
        return new MaskerRegistry();
    }

    /**
     * Registers or replaces a named {@link ValueMasker}.
     *
     * @param name   the masker name; trimmed and uppercased with {@link Locale#ROOT}
     * @param masker the masking strategy to register
     * @return this registry for fluent chaining
     * @throws IllegalArgumentException if {@code name} is {@code null} or blank
     * @throws NullPointerException     if {@code masker} is {@code null}
     */
    public MaskerRegistry register(String name, ValueMasker masker) {
        String key = normalizeRequiredName(name);
        Objects.requireNonNull(masker, "masker must not be null");
        maskers.put(key, masker);
        return this;
    }

    /**
     * Resolves a masker by name after trimming and uppercasing with {@link Locale#ROOT}.
     *
     * @param name the masker name, may be {@code null} or blank
     * @return the registered {@link ValueMasker}, or {@code null} if {@code name} is blank or unregistered
     */
    @Nullable
    public ValueMasker resolve(@Nullable String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return maskers.get(trimmed.toUpperCase(Locale.ROOT));
    }

    /**
     * Resolves a masker by name, returning {@link MaskType#NONE} if blank or unregistered.
     *
     * @param name the masker name, may be {@code null} or blank
     * @return the registered {@link ValueMasker}, or {@link MaskType#NONE} if missing
     */
    public ValueMasker resolveOrNone(@Nullable String name) {
        ValueMasker resolved = resolve(name);
        return resolved == null ? MaskType.NONE : resolved;
    }

    /**
     * Returns an unmodifiable snapshot of all currently registered maskers.
     *
     * @return an unmodifiable copy of the registry entries
     */
    public Map<String, ValueMasker> asMap() {
        return Map.copyOf(maskers);
    }

    private static String normalizeRequiredName(String name) {
        if (name == null) {
            throw new IllegalArgumentException("Masker name must not be null or blank");
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("Masker name must not be null or blank");
        }
        return trimmed.toUpperCase(Locale.ROOT);
    }
}
