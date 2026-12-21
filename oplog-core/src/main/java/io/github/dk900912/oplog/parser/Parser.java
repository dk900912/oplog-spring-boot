package io.github.dk900912.oplog.parser;

/**
 * Strategy interface for resolving metadata values from an invocation or annotation source.
 *
 * @param <T> the input target type accepted by this parser
 * @author dukui
 */
public interface Parser<T> {

    /**
     * Parse the given target into a resolved value.
     *
     * @param target the parsable target
     * @return the parsed value, or {@code null} if unavailable
     */
    Object parse(T target);

}
