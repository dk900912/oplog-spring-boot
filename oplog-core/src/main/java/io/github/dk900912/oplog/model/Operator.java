package io.github.dk900912.oplog.model;

import org.jspecify.annotations.Nullable;

import java.util.StringJoiner;

/**
 * Value object representing the actor who performed an audited operation.
 *
 * @author dukui
 */
public class Operator {

    private String operatorId;


    private String operatorName;

    private @Nullable String ip;

    public Operator() {
    }

    public Operator(String operatorId, String operatorName) {
        this.operatorId = operatorId;
        this.operatorName = operatorName;
    }

    public Operator(String operatorId, String operatorName, @Nullable String ip) {
        this.operatorId = operatorId;
        this.operatorName = operatorName;
        this.ip = ip;
    }

    public String getOperatorId() {
        return operatorId;
    }

    public void setOperatorId(String operatorId) {
        this.operatorId = operatorId;
    }

    public String getOperatorName() {
        return operatorName;
    }

    public void setOperatorName(String operatorName) {
        this.operatorName = operatorName;
    }

    public @Nullable String getIp() {
        return ip;
    }

    public void setIp(@Nullable String ip) {
        this.ip = ip;
    }

    @Override
    public String toString() {
        return new StringJoiner(", ", "[", "]")
                .add("operatorId='" + operatorId + "'")
                .add("operatorName='" + operatorName + "'")
                .add("ip='" + ip + "'")
                .toString();
    }

    public static OperatorBuilder builder() {
        return new OperatorBuilder();
    }

    public static final class OperatorBuilder {

        private String operatorId;

        private String operatorName;

        private @Nullable String ip;

        private OperatorBuilder() {
        }

        public OperatorBuilder withOperatorId(String operatorId) {
            this.operatorId = operatorId;
            return this;
        }

        public OperatorBuilder withOperatorName(String operatorName) {
            this.operatorName = operatorName;
            return this;
        }

        public OperatorBuilder withIp(@Nullable String ip) {
            this.ip = ip;
            return this;
        }

        /**
         * build operator
         *
         * @return operator
         */
        public Operator build() {
            Operator operator = new Operator();
            operator.setOperatorId(operatorId);
            operator.setOperatorName(operatorName);
            operator.setIp(ip);
            return operator;
        }
    }
}
