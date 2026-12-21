package io.github.dk900912.oplog.autoconfigure;

import io.github.dk900912.oplog.support.diff.DiffMode;
import io.github.dk900912.oplog.support.diff.DiffOptions;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.NestedConfigurationProperty;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Configuration properties bound under the {@code spring.oplog} prefix for
 * customizing operation logging behavior, AOP advisor ordering, and diff options.
 *
 * @author dukui
 */
@ConfigurationProperties(prefix = OpLogProperties.OPLOG_PREFIX)
public class OpLogProperties {

    public static final String OPLOG_PREFIX = "spring.oplog";

    private Boolean enabled = true;

    @NestedConfigurationProperty
    private Advisor advisor = new Advisor();

    @NestedConfigurationProperty
    private Diff diff = new Diff();

    /**
     * multi-tenant
     */
    private String tenant;

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public Advisor getAdvisor() {
        return advisor;
    }

    public void setAdvisor(Advisor advisor) {
        this.advisor = advisor == null ? new Advisor() : advisor;
    }

    public Diff getDiff() {
        return diff;
    }

    public void setDiff(Diff diff) {
        this.diff = diff == null ? new Diff() : diff;
    }

    public String getTenant() {
        return tenant;
    }

    public void setTenant(String tenant) {
        this.tenant = tenant;
    }

    public static class Advisor {
        /**
         * Indicate the order of operation-log advisor.
         * Null means unset (allows {@code @EnableOperationLog(order = ...)} to take effect).
         */
        private Integer order;

        public Integer getOrder() {
            return order;
        }

        public void setOrder(Integer order) {
            this.order = order;
        }
    }

    public static class Diff {

        private boolean enabled = true;

        private DiffMode mode = DiffMode.NESTED_PATH;

        private boolean treatNullAsEmpty = true;

        private boolean diffOnFailure = false;

        private Set<String> ignoreFields = new LinkedHashSet<>();

        private int maxDepth = DiffOptions.DEFAULT_MAX_DEPTH;

        private int maxStringLength = DiffOptions.DEFAULT_MAX_STRING_LENGTH;

        private int maxCollectionSize = DiffOptions.DEFAULT_MAX_COLLECTION_SIZE;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public DiffMode getMode() {
            return mode;
        }

        public void setMode(DiffMode mode) {
            this.mode = mode;
        }

        public boolean isTreatNullAsEmpty() {
            return treatNullAsEmpty;
        }

        public void setTreatNullAsEmpty(boolean treatNullAsEmpty) {
            this.treatNullAsEmpty = treatNullAsEmpty;
        }

        public boolean isDiffOnFailure() {
            return diffOnFailure;
        }

        public void setDiffOnFailure(boolean diffOnFailure) {
            this.diffOnFailure = diffOnFailure;
        }

        public Set<String> getIgnoreFields() {
            return ignoreFields;
        }

        public void setIgnoreFields(Set<String> ignoreFields) {
            this.ignoreFields = ignoreFields == null ? new LinkedHashSet<>() : ignoreFields;
        }

        public int getMaxDepth() {
            return maxDepth;
        }

        public void setMaxDepth(int maxDepth) {
            this.maxDepth = maxDepth;
        }

        public int getMaxStringLength() {
            return maxStringLength;
        }

        public void setMaxStringLength(int maxStringLength) {
            this.maxStringLength = maxStringLength;
        }

        public int getMaxCollectionSize() {
            return maxCollectionSize;
        }

        public void setMaxCollectionSize(int maxCollectionSize) {
            this.maxCollectionSize = maxCollectionSize;
        }

        public DiffOptions toDiffOptions() {
            return DiffOptions.builder()
                    .enabled(enabled)
                    .mode(mode)
                    .treatNullAsEmpty(treatNullAsEmpty)
                    .ignoreFields(ignoreFields)
                    .maxDepth(maxDepth)
                    .maxStringLength(maxStringLength)
                    .maxCollectionSize(maxCollectionSize)
                    .build();
        }
    }
}
