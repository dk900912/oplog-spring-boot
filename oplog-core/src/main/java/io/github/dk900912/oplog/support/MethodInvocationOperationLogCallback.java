package io.github.dk900912.oplog.support;

import org.aopalliance.intercept.MethodInvocation;

/**
 * Base {@link OperationLogCallback} implementation retaining the intercepted AOP
 * {@link MethodInvocation} for metadata and SpEL resolution.
 *
 * @param <T> the return type of the target operation
 * @param <E> the exception type that may be thrown by the target operation
 * @author dukui
 */
public abstract class MethodInvocationOperationLogCallback<T, E extends Throwable> implements OperationLogCallback<T, E> {

	protected final MethodInvocation invocation;

	protected MethodInvocationOperationLogCallback(MethodInvocation invocation) {
		this.invocation = invocation;
	}

	public MethodInvocation getInvocation() {
		return invocation;
	}

}
