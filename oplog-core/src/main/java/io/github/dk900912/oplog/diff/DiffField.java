package io.github.dk900912.oplog.diff;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Optional metadata annotation for customizing how a field, accessor method, or record
 * component is labeled, ordered, masked, formatted, or excluded in diff results.
 *
 * @author dukui
 */
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface DiffField {

    /**
     * Human-readable display label (e.g. "VPC名称"). Defaults to the field name when empty.
     */
    String name() default "";

    /**
     * Sort order in diff output (smaller comes first). Unspecified fields stay after explicitly ordered ones.
     */
    int order() default Integer.MAX_VALUE;

    /**
     * Whether to exclude this field from diffing.
     */
    boolean ignore() default false;

    /**
     * Built-in masking strategy applied to sensitive values in diff output.
     */
    MaskType mask() default MaskType.NONE;

    /**
     * Named masking strategy resolved via {@link MaskerRegistry}. Takes precedence over {@link #mask()}
     * when non-blank. If the configured name is not found in the registry, falls back to {@link #mask()}.
     */
    String maskName() default "";

    /**
     * Optional {@link java.time.format.DateTimeFormatter} / {@link java.text.SimpleDateFormat} pattern
     * used to populate {@code beforeText}/{@code afterText}.
     */
    String dateFormat() default "";

}
