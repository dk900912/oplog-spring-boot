package io.github.dk900912.oplog.support.diff;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Strategy interface for computing structured differences between two object snapshots.
 *
 * @author dukui
 */
public interface DiffEngine {

    List<FieldDiff> diff(@Nullable Object before, @Nullable Object after, DiffOptions options);

    default List<FieldDiff> diff(@Nullable Object before, @Nullable Object after) {
        return diff(before, after, DiffOptions.defaults());
    }
}
