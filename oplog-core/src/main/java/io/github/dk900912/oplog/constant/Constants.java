package io.github.dk900912.oplog.constant;

/**
 * Shared constant keys and defaults used across the operation log framework.
 *
 * @author dukui
 */
public final class Constants {

    private Constants() {}

    public static final String REQUEST_MAPPING_DELIMITER = "/";

    public static final String DEFAULT_CONTEXT_STRATEGY = "THREAD_LOCAL";

    public static final String CONTEXT_STRATEGY_SYSTEM_PROPERTY = "spring.oplog.context.strategy";

    public static final String RESULT_VARIABLE = "result";

    public static final String TENANT = "tenant";

    public static final String ORDER = "order";

}
