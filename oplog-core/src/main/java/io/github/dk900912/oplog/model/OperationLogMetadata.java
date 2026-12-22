package io.github.dk900912.oplog.model;

import java.util.Set;

/**
 * Immutable parsed metadata extracted from {@link io.github.dk900912.oplog.annotation.OperationLog}.
 *
 * @param bizCategory standard business category (defaults to {@link BizCategory#CUSTOM})
 * @param bizCategoryCode optional custom domain category code overriding {@code bizCategory.name()} when non-blank
 * @param bizTarget SpEL or literal description of the operation target
 * @param bizNo SpEL or literal business identifier
 * @param before SpEL expression evaluated before execution for the previous snapshot
 * @param after SpEL expression evaluated after execution for the current snapshot
 * @param ignoreFields method-level field names or dot paths excluded from diffing
 * @author dukui
 */
public record OperationLogMetadata(
        BizCategory bizCategory,
        String bizCategoryCode,
        String bizTarget,
        String bizNo,
        String before,
        String after,
        Set<String> ignoreFields
) {

    /**
     * Backwards-compatible constructor omitting {@code bizCategoryCode}.
     */
    public OperationLogMetadata(
            BizCategory bizCategory,
            String bizTarget,
            String bizNo,
            String before,
            String after,
            Set<String> ignoreFields
    ) {
        this(bizCategory, "", bizTarget, bizNo, before, after, ignoreFields);
    }
}
