package io.github.dk900912.oplog.support.diff;

import java.util.List;

/**
 * Strategy interface for rendering structured {@link FieldDiff} lists into human-readable text.
 *
 * @author dukui
 */
public interface DiffFormatter {

    String format(List<FieldDiff> diffs);
}
