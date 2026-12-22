package io.github.dk900912.oplog.diff;

import org.jspecify.annotations.Nullable;

/**
 * Strategy interface for masking sensitive values before they are stored in diff output.
 *
 * @author dukui
 */
@FunctionalInterface
public interface ValueMasker {

    /**
     * Masks the supplied value for safe persistence and display.
     *
     * @param value the raw value to mask, may be {@code null}
     * @return the masked value, or {@code null}
     */
    @Nullable
    Object mask(@Nullable Object value);
}
