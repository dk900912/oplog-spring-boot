package io.github.dk900912.oplog.model;

import java.util.Set;

/**
 * Immutable parsed metadata extracted from {@link io.github.dk900912.oplog.annotation.OperationLog}.
 *
 * @author dukui
 */
public record OperationLogMetadata(
        BizCategory bizCategory,
        String bizTarget,
        String bizNo,
        String before,
        String after,
        Set<String> ignoreFields
) {
}
