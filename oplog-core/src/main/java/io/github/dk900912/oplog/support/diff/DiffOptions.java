package io.github.dk900912.oplog.support.diff;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Immutable runtime configuration options for {@link DiffEngine}.
 *
 * @author dukui
 */
public record DiffOptions(
        boolean enabled,
        DiffMode mode,
        boolean treatNullAsEmpty,
        Set<String> ignoreFields,
        int maxDepth,
        int maxStringLength,
        int maxCollectionSize
) {
    public static final int DEFAULT_MAX_DEPTH = 5;
    public static final int DEFAULT_MAX_STRING_LENGTH = 512;
    public static final int DEFAULT_MAX_COLLECTION_SIZE = 50;

    public DiffOptions {
        mode = mode == null ? DiffMode.NESTED_PATH : mode;
        ignoreFields = sanitizeIgnoreFields(ignoreFields);
        maxDepth = maxDepth <= 0 ? DEFAULT_MAX_DEPTH : maxDepth;
        maxStringLength = maxStringLength <= 0 ? DEFAULT_MAX_STRING_LENGTH : maxStringLength;
        maxCollectionSize = maxCollectionSize <= 0 ? DEFAULT_MAX_COLLECTION_SIZE : maxCollectionSize;
    }

    private static Set<String> sanitizeIgnoreFields(Set<String> fields) {
        if (fields == null || fields.isEmpty()) {
            return Collections.emptySet();
        }
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        for (String field : fields) {
            if (field != null && !field.isEmpty()) {
                clean.add(field);
            }
        }
        return clean.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(clean);
    }

    public static DiffOptions defaults() {
        return new DiffOptions(
                true,
                DiffMode.NESTED_PATH,
                true,
                Collections.emptySet(),
                DEFAULT_MAX_DEPTH,
                DEFAULT_MAX_STRING_LENGTH,
                DEFAULT_MAX_COLLECTION_SIZE
        );
    }

    public DiffOptions mergeIgnoreFields(Set<String> additional) {
        if (additional == null || additional.isEmpty()) {
            return this;
        }
        Set<String> merged = new LinkedHashSet<>(this.ignoreFields);
        merged.addAll(additional);
        return new DiffOptions(enabled, mode, treatNullAsEmpty, merged, maxDepth, maxStringLength, maxCollectionSize);
    }

    public boolean isIgnored(String fieldName, String path) {
        return ignoreFields.contains(fieldName) || ignoreFields.contains(path);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private boolean enabled = true;
        private DiffMode mode = DiffMode.NESTED_PATH;
        private boolean treatNullAsEmpty = true;
        private Set<String> ignoreFields = Collections.emptySet();
        private int maxDepth = DEFAULT_MAX_DEPTH;
        private int maxStringLength = DEFAULT_MAX_STRING_LENGTH;
        private int maxCollectionSize = DEFAULT_MAX_COLLECTION_SIZE;

        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        public Builder mode(DiffMode mode) {
            this.mode = mode;
            return this;
        }

        public Builder treatNullAsEmpty(boolean treatNullAsEmpty) {
            this.treatNullAsEmpty = treatNullAsEmpty;
            return this;
        }

        public Builder ignoreFields(Set<String> ignoreFields) {
            this.ignoreFields = ignoreFields;
            return this;
        }

        public Builder maxDepth(int maxDepth) {
            this.maxDepth = maxDepth;
            return this;
        }

        public Builder maxStringLength(int maxStringLength) {
            this.maxStringLength = maxStringLength;
            return this;
        }

        public Builder maxCollectionSize(int maxCollectionSize) {
            this.maxCollectionSize = maxCollectionSize;
            return this;
        }

        public DiffOptions build() {
            return new DiffOptions(enabled, mode, treatNullAsEmpty, ignoreFields, maxDepth, maxStringLength, maxCollectionSize);
        }
    }
}
