package io.github.dk900912.oplog.model;

import io.github.dk900912.oplog.diff.DiffSpec;
import org.jspecify.annotations.Nullable;

import java.util.StringJoiner;

/**
 * Per-invocation operation log descriptor storing resolved metadata, deferred SpEL
 * expressions, and the associated {@link DiffSpec}.
 *
 * @author dukui
 */
public class OperationLogInfo {

    private BizCategory bizCategory;

    private @Nullable String bizCategoryCode;

    private String bizTarget;

    private String bizTargetExpr;

    private String bizNo;

    private String bizNoExpr;

    private DiffSpec diffSpec;

    public OperationLogInfo(BizCategory bizCategory,
                            String bizTarget,
                            @Nullable String bizNo,
                            @Nullable String bizNoExpr,
                            @Nullable DiffSpec diffSpec) {
        this(bizCategory, null, bizTarget, null, bizNo, bizNoExpr, diffSpec);
    }

    public OperationLogInfo(BizCategory bizCategory,
                            @Nullable String bizTarget,
                            @Nullable String bizTargetExpr,
                            @Nullable String bizNo,
                            @Nullable String bizNoExpr,
                            @Nullable DiffSpec diffSpec) {
        this(bizCategory, null, bizTarget, bizTargetExpr, bizNo, bizNoExpr, diffSpec);
    }

    public OperationLogInfo(BizCategory bizCategory,
                            @Nullable String bizCategoryCode,
                            @Nullable String bizTarget,
                            @Nullable String bizTargetExpr,
                            @Nullable String bizNo,
                            @Nullable String bizNoExpr,
                            @Nullable DiffSpec diffSpec) {
        this.bizCategory = bizCategory;
        this.bizCategoryCode = bizCategoryCode;
        this.bizTarget = bizTarget;
        this.bizTargetExpr = bizTargetExpr;
        this.bizNo = bizNo;
        this.bizNoExpr = bizNoExpr;
        this.diffSpec = diffSpec == null ? DiffSpec.empty() : diffSpec;
    }

    public BizCategory getBizCategory() {
        return bizCategory;
    }

    public void setBizCategory(BizCategory bizCategory) {
        this.bizCategory = bizCategory;
    }

    public @Nullable String getBizCategoryCode() {
        return bizCategoryCode;
    }

    public void setBizCategoryCode(@Nullable String bizCategoryCode) {
        this.bizCategoryCode = bizCategoryCode;
    }

    public String getBizTarget() {
        return bizTarget;
    }

    public void setBizTarget(String bizTarget) {
        this.bizTarget = bizTarget;
    }

    public String getBizTargetExpr() {
        return bizTargetExpr;
    }

    public void setBizTargetExpr(String bizTargetExpr) {
        this.bizTargetExpr = bizTargetExpr;
    }

    public String getBizNo() {
        return bizNo;
    }

    public void setBizNo(String bizNo) {
        this.bizNo = bizNo;
    }

    public String getBizNoExpr() {
        return bizNoExpr;
    }

    public void setBizNoExpr(String bizNoExpr) {
        this.bizNoExpr = bizNoExpr;
    }

    public DiffSpec getDiffSpec() {
        return diffSpec;
    }

    public void setDiffSpec(DiffSpec diffSpec) {
        this.diffSpec = diffSpec == null ? DiffSpec.empty() : diffSpec;
    }

    @Override
    public String toString() {
        StringJoiner joiner = new StringJoiner(", ", "{", "}")
                .add("bizCategory=" + bizCategory);
        if (bizCategoryCode != null && !bizCategoryCode.isBlank()) {
            joiner.add("bizCategoryCode=" + bizCategoryCode);
        }
        return joiner
                .add("bizTarget=" + bizTarget)
                .add("bizNo=" + bizNo)
                .add("diffSpec=" + diffSpec)
                .toString();
    }
}
