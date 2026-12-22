package io.github.dk900912.oplog.annotation;

import io.github.dk900912.oplog.model.BizCategory;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method (or composed meta-annotation) for declarative operation log recording
 * and optional before/after state diffing.
 *
 * @author dukui
 */
@Target({ElementType.METHOD, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface OperationLog {

    /**
     * Standard business operation category for this invocation.
     * Defaults to {@link BizCategory#CUSTOM} when using {@link #bizCategoryCode()}.
     */
    BizCategory bizCategory() default BizCategory.CUSTOM;

    /**
     * Custom domain operation category code (for example, {@code "APPROVE"}, {@code "DEPLOY"},
     * or {@code "ROLLBACK"}).
     * <p>
     * When non-blank, it overrides {@link BizCategory#name()} in
     * {@code LogRecord.operationCategoryCode}.
     */
    String bizCategoryCode() default "";

    String bizTarget();

    String bizNo();

    /**
     * SpEL expression evaluated before target method execution to obtain the previous snapshot.
     * <p>
     * e.g. {@code "@vpcService.findById(#req.id)"}
     */
    String before() default "";

    /**
     * SpEL expression evaluated after target method execution (when succeeded) to obtain the current snapshot.
     * <p>
     * Supports {@code #result} for the target method return value.
     * e.g. {@code "#result"}, {@code "#vpc"}, or {@code "@vpcService.findById(#req.id)"}
     */
    String after() default "";

    /**
     * Method-level field names or dot paths to ignore during diffing (merged with global ignoreFields).
     */
    String[] ignoreFields() default {};

}
