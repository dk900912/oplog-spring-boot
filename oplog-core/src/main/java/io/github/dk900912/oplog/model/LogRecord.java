package io.github.dk900912.oplog.model;

import io.github.dk900912.oplog.diff.FieldDiff;
import org.jspecify.annotations.Nullable;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;

/**
 * Mutable fluent audit log DTO produced for each {@code @OperationLog} invocation or
 * {@link io.github.dk900912.oplog.support.OperationLogTemplate#execute} call.
 * <p>
 * Instances are safe to enrich before or during persistence (for example, via
 * {@link io.github.dk900912.oplog.service.LogRecordCustomizer}), but callers should avoid
 * concurrent mutation after handing the record off to
 * {@link io.github.dk900912.oplog.service.LogRecordPersistenceService#persist(LogRecord)}.
 * <p>
 * Its {@link #toString()} intentionally omits {@code previousContent} and {@code currentContent}
 * so raw snapshots are not leaked into application logs.
 *
 * @author dukui
 */
public class LogRecord {

    private String operationLogId;

    private String tenant;

    private String operatorId;

    private String operatorName;

    private String operatorIp;

    private String operationTarget;

    private BizCategory operationCategory;

    private @Nullable String operationCategoryCode;

    private String bizNo;

    private boolean operationResult;

    private String requestMapping;

    private LocalDateTime operationTime;

    private Long targetExecutionTime;

    private Object previousContent;

    private Object currentContent;

    private List<FieldDiff> contentDiff = Collections.emptyList();

    private String contentDiffText;

    private @Nullable String errorMessage;

    private Map<String, Object> extensions = new LinkedHashMap<>();

    public String getOperationLogId() {
        return operationLogId;
    }

    public LogRecord setOperationLogId(String operationLogId) {
        this.operationLogId = operationLogId;
        return this;
    }

    public String getTenant() {
        return tenant;
    }

    public LogRecord setTenant(String tenant) {
        this.tenant = tenant;
        return this;
    }

    public String getOperatorId() {
        return operatorId;
    }

    public LogRecord setOperatorId(String operatorId) {
        this.operatorId = operatorId;
        return this;
    }

    public String getOperatorName() {
        return operatorName;
    }

    public LogRecord setOperatorName(String operatorName) {
        this.operatorName = operatorName;
        return this;
    }

    public String getOperatorIp() {
        return operatorIp;
    }

    public LogRecord setOperatorIp(String operatorIp) {
        this.operatorIp = operatorIp;
        return this;
    }

    public String getOperationTarget() {
        return operationTarget;
    }

    public LogRecord setOperationTarget(String operationTarget) {
        this.operationTarget = operationTarget;
        return this;
    }

    public BizCategory getOperationCategory() {
        return operationCategory;
    }

    public LogRecord setOperationCategory(BizCategory operationCategory) {
        this.operationCategory = operationCategory;
        return this;
    }

    public @Nullable String getOperationCategoryCode() {
        return operationCategoryCode;
    }

    public LogRecord setOperationCategoryCode(@Nullable String operationCategoryCode) {
        this.operationCategoryCode = operationCategoryCode;
        return this;
    }

    /**
     * Return the effective category code for this record: {@link #operationCategoryCode}
     * when non-blank, otherwise {@link BizCategory#name()} if {@link #operationCategory}
     * is present, or {@code null}.
     */
    public @Nullable String effectiveCategoryCode() {
        if (operationCategoryCode != null && !operationCategoryCode.isBlank()) {
            return operationCategoryCode.trim();
        }
        return operationCategory == null ? null : operationCategory.name();
    }

    public String getBizNo() {
        return bizNo;
    }

    public LogRecord setBizNo(String bizNo) {
        this.bizNo = bizNo;
        return this;
    }

    public boolean isOperationResult() {
        return operationResult;
    }

    public LogRecord setOperationResult(boolean operationResult) {
        this.operationResult = operationResult;
        return this;
    }

    public String getRequestMapping() {
        return requestMapping;
    }

    public LogRecord setRequestMapping(String requestMapping) {
        this.requestMapping = requestMapping;
        return this;
    }

    public LocalDateTime getOperationTime() {
        return operationTime;
    }

    public LogRecord setOperationTime(LocalDateTime operationTime) {
        this.operationTime = operationTime;
        return this;
    }

    public Long getTargetExecutionTime() {
        return targetExecutionTime;
    }

    public LogRecord setTargetExecutionTime(Long targetExecutionTime) {
        this.targetExecutionTime = targetExecutionTime;
        return this;
    }

    public Object getPreviousContent() {
        return previousContent;
    }

    public LogRecord setPreviousContent(Object previousContent) {
        this.previousContent = previousContent;
        return this;
    }

    public Object getCurrentContent() {
        return currentContent;
    }

    public LogRecord setCurrentContent(Object currentContent) {
        this.currentContent = currentContent;
        return this;
    }

    public List<FieldDiff> getContentDiff() {
        return contentDiff;
    }

    public LogRecord setContentDiff(List<FieldDiff> contentDiff) {
        this.contentDiff = contentDiff == null ? Collections.emptyList() : contentDiff;
        return this;
    }

    public String getContentDiffText() {
        return contentDiffText;
    }

    public LogRecord setContentDiffText(String contentDiffText) {
        this.contentDiffText = contentDiffText;
        return this;
    }

    public @Nullable String getErrorMessage() {
        return errorMessage;
    }

    public LogRecord setErrorMessage(@Nullable String errorMessage) {
        this.errorMessage = errorMessage;
        return this;
    }

    public Map<String, Object> getExtensions() {
        return extensions;
    }

    public LogRecord setExtensions(@Nullable Map<String, Object> extensions) {
        this.extensions = extensions == null ? new LinkedHashMap<>() : new LinkedHashMap<>(extensions);
        return this;
    }

    public LogRecord putExtension(@Nullable String key, @Nullable Object value) {
        if (key != null && !key.isBlank()) {
            this.extensions.put(key, value);
        }
        return this;
    }

    @Override
    public String toString() {
        return new StringJoiner(", ", "[", "]")
                .add("operationLogId='" + operationLogId + "'")
                .add("tenant='" + tenant + "'")
                .add("operatorId='" + operatorId + "'")
                .add("operatorName='" + operatorName + "'")
                .add("operatorIp='" + operatorIp + "'")
                .add("operationTarget='" + operationTarget + "'")
                .add("requestMapping='" + requestMapping + "'")
                .add("operationCategory='" + operationCategory + "'")
                .add("operationCategoryCode='" + operationCategoryCode + "'")
                .add("bizNo='" + bizNo + "'")
                .add("operationResult='" + operationResult + "'")
                .add("operationTime='" + operationTime + "'")
                .add("targetExecutionTime='" + targetExecutionTime + "'")
                .add("contentDiff=" + contentDiff)
                .add("contentDiffText='" + contentDiffText + "'")
                .add("errorMessage='" + errorMessage + "'")
                .add("extensions=" + extensions)
                .toString();
    }

    public static LogRecordBuilder builder() {
        return new LogRecordBuilder();
    }

    public static final class LogRecordBuilder {

        private String operationLogId;

        private String tenant;

        private String operatorId;

        private String operatorName;

        private String operatorIp;

        private String operationTarget;

        private BizCategory operationCategory;

        private @Nullable String operationCategoryCode;

        private String bizNo;

        private boolean operationResult;

        private String requestMapping;

        private LocalDateTime operationTime;

        private Long targetExecutionTime;

        private Object previousContent;

        private Object currentContent;

        private List<FieldDiff> contentDiff = Collections.emptyList();

        private String contentDiffText;

        private @Nullable String errorMessage;

        private Map<String, Object> extensions = new LinkedHashMap<>();

        private LogRecordBuilder() {}

        public LogRecordBuilder withOperationLogId(String operationLogId) {
            this.operationLogId = operationLogId;
            return this;
        }

        public LogRecordBuilder withTenant(String tenant) {
            this.tenant = tenant;
            return this;
        }

        public LogRecordBuilder withOperatorId(String operatorId) {
            this.operatorId = operatorId;
            return this;
        }

        public LogRecordBuilder withOperatorName(String operatorName) {
            this.operatorName = operatorName;
            return this;
        }

        public LogRecordBuilder withOperatorIp(String operatorIp) {
            this.operatorIp = operatorIp;
            return this;
        }

        public LogRecordBuilder withOperationTarget(String operationTarget) {
            this.operationTarget = operationTarget;
            return this;
        }

        public LogRecordBuilder withOperationCategory(BizCategory operationCategory) {
            this.operationCategory = operationCategory;
            return this;
        }

        public LogRecordBuilder withOperationCategoryCode(@Nullable String operationCategoryCode) {
            this.operationCategoryCode = operationCategoryCode;
            return this;
        }

        public LogRecordBuilder withBizNo(String bizNo) {
            this.bizNo = bizNo;
            return this;
        }

        public LogRecordBuilder withOperationResult(boolean operationResult) {
            this.operationResult = operationResult;
            return this;
        }

        public LogRecordBuilder withRequestMapping(String requestMapping) {
            this.requestMapping = requestMapping;
            return this;
        }

        public LogRecordBuilder withOperationTime(LocalDateTime operationTime) {
            this.operationTime = operationTime;
            return this;
        }

        public LogRecordBuilder withTargetExecutionTime(Long targetExecutionTime) {
            this.targetExecutionTime = targetExecutionTime;
            return this;
        }

        public LogRecordBuilder withPreviousContent(Object previousContent) {
            this.previousContent = previousContent;
            return this;
        }

        public LogRecordBuilder withCurrentContent(Object currentContent) {
            this.currentContent = currentContent;
            return this;
        }

        public LogRecordBuilder withContentDiff(List<FieldDiff> contentDiff) {
            this.contentDiff = contentDiff == null ? Collections.emptyList() : contentDiff;
            return this;
        }

        public LogRecordBuilder withContentDiffText(String contentDiffText) {
            this.contentDiffText = contentDiffText;
            return this;
        }

        public LogRecordBuilder withErrorMessage(@Nullable String errorMessage) {
            this.errorMessage = errorMessage;
            return this;
        }

        public LogRecordBuilder withExtensions(@Nullable Map<String, Object> extensions) {
            this.extensions = extensions == null ? new LinkedHashMap<>() : new LinkedHashMap<>(extensions);
            return this;
        }

        public LogRecordBuilder withExtension(@Nullable String key, @Nullable Object value) {
            if (key != null && !key.isBlank()) {
                this.extensions.put(key, value);
            }
            return this;
        }

        public LogRecord build() {
            return new LogRecord()
                    .setOperationLogId(operationLogId)
                    .setTenant(tenant)
                    .setOperatorId(operatorId)
                    .setOperatorName(operatorName)
                    .setOperatorIp(operatorIp)
                    .setOperationCategory(operationCategory)
                    .setOperationCategoryCode(operationCategoryCode)
                    .setBizNo(bizNo)
                    .setOperationTarget(operationTarget)
                    .setRequestMapping(requestMapping)
                    .setOperationResult(operationResult)
                    .setOperationTime(operationTime)
                    .setTargetExecutionTime(targetExecutionTime)
                    .setPreviousContent(previousContent)
                    .setCurrentContent(currentContent)
                    .setContentDiff(contentDiff)
                    .setContentDiffText(contentDiffText)
                    .setErrorMessage(errorMessage)
                    .setExtensions(extensions);
        }
    }
}
