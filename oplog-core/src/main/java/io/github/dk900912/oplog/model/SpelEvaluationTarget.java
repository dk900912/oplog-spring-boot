package io.github.dk900912.oplog.model;

import org.aopalliance.intercept.MethodInvocation;

/**
 * Input carrier passed to SpEL-based parsers containing the intercepted invocation,
 * the optional return value, and the raw expression or literal target string.
 *
 * @author dukui
 */
public class SpelEvaluationTarget {

    private MethodInvocation methodInvocation;

    private Object result;

    private String originParsableTarget;

    public SpelEvaluationTarget(MethodInvocation methodInvocation, Object result, String originParsableTarget) {
        this.methodInvocation = methodInvocation;
        this.result = result;
        this.originParsableTarget = originParsableTarget;
    }

    public MethodInvocation getMethodInvocation() {
        return methodInvocation;
    }

    public void setMethodInvocation(MethodInvocation methodInvocation) {
        this.methodInvocation = methodInvocation;
    }

    public Object getResult() {
        return result;
    }

    public void setResult(Object result) {
        this.result = result;
    }

    public String getOriginParsableTarget() {
        return originParsableTarget;
    }

    public void setOriginParsableTarget(String originParsableTarget) {
        this.originParsableTarget = originParsableTarget;
    }
}