package io.github.dk900912.oplog.autoconfigure;

import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables Spring AOP-based operation logging infrastructure by importing
 * {@link OperationLogConfiguration}.
 *
 * <p>Optional attributes allow specifying a default tenant identifier and the
 * advisor execution order when multiple AOP advices apply to the same join point.
 *
 * @author dukui
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Import(OperationLogConfiguration.class)
public @interface EnableOperationLog {

    /**
     * Specify the default tenant identifier attached to generated log records.
     *
     * @return the tenant identifier, or an empty string if unset
     */
    String tenant() default "";

    /**
     * Indicate the ordering of the execution of the operation-log advisor
     * when multiple advices are applied at a specific join point.
     *
     * @return the advisor order value
     */
    int order() default Ordered.LOWEST_PRECEDENCE;
}
