package io.github.dk900912.oplog.support.diff;

/**
 * Controls how deeply a {@link DiffEngine} traverses nested objects.
 *
 * @author dukui
 */
public enum DiffMode {
    /**
     * Recursively compares nested objects and produces flat leaf paths such as {@code address.city}.
     */
    NESTED_PATH,
    /**
     * Compares only top-level properties without recursing into nested objects.
     */
    TOP_LEVEL
}
