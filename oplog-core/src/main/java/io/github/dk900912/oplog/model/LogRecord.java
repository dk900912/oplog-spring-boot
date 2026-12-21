package io.github.dk900912.oplog.model;

import io.github.dk900912.oplog.support.diff.FieldDiff;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.StringJoiner;

/**
 * Immutable-style audit log record produced for each {@code @OperationLog} invocation or
 * {@link io.github.dk900912.oplog.support.OperationLogTemplate#execute} call.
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

    private String bizNo;

    private boolean operationResult;

    private String requestMapping;

    private LocalDateTime operationTime;

    private Long targetExecutionTime;

    private Object previousContent;

    private Object currentContent;

    private List<FieldDiff> contentDiff = Collections.emptyList();

    private String contentDiffText;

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
                .add("bizNo='" + bizNo + "'")
                .add("operationResult='" + operationResult + "'")
                .add("operationTime='" + operationTime + "'")
                .add("targetExecutionTime='" + targetExecutionTime + "'")
                .add("contentDiff=" + contentDiff)
                .add("contentDiffText='" + contentDiffText + "'")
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

        private String bizNo;

        private boolean operationResult;

        private String requestMapping;

        private LocalDateTime operationTime;

        private Long targetExecutionTime;

        private Object previousContent;

        private Object currentContent;

        private List<FieldDiff> contentDiff = Collections.emptyList();

        private String contentDiffText;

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

        public LogRecord build() {
            return new LogRecord()
                    .setOperationLogId(operationLogId)
                    .setTenant(tenant)
                    .setOperatorId(operatorId)
                    .setOperatorName(operatorName)
                    .setOperatorIp(operatorIp)
                    .setOperationCategory(operationCategory)
                    .setBizNo(bizNo)
                    .setOperationTarget(operationTarget)
                    .setRequestMapping(requestMapping)
                    .setOperationResult(operationResult)
                    .setOperationTime(operationTime)
                    .setTargetExecutionTime(targetExecutionTime)
                    .setPreviousContent(previousContent)
                    .setCurrentContent(currentContent)
                    .setContentDiff(contentDiff)
                    .setContentDiffText(contentDiffText);
        }
    }
}
