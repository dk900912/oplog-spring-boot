package io.github.dk900912.oplog.context;

import org.springframework.core.AttributeAccessorSupport;

import java.util.Objects;
import java.util.StringJoiner;

/**
 * Default {@link OperationLogContext} implementation backed by Spring's {@link AttributeAccessorSupport}.
 * <p>
 * Its {@link #toString()} intentionally omits raw snapshot attributes to prevent leaking large
 * or sensitive payloads into debug logs.
 *
 * @author dukui
 */
public final class OperationLogContextSupport extends AttributeAccessorSupport implements OperationLogContext {

    private final OperationLogContext parent;

    public OperationLogContextSupport(OperationLogContext parent) {
        super();
        this.parent = parent;
    }

    @Override
    public OperationLogContext getParent() {
        return parent;
    }

    @Override
    public String toString() {
        StringJoiner stringJoiner = new StringJoiner(", ", "OperationLogContextSupport[", "]")
                .add("id='" + System.identityHashCode(this) + "'")
                .add("parent='" + (Objects.isNull(this.getParent()) ? 0 : System.identityHashCode(this.getParent())) + "'");
        for (String attributeName : attributeNames()) {
            if (PREVIOUS_CONTENT.equals(attributeName)
                    || CURRENT_CONTENT.equals(attributeName)
                    || HAS_CURRENT_CONTENT.equals(attributeName)) {
                continue;
            }
            Object attributeValue = getAttribute(attributeName);
            stringJoiner.add(attributeName + "='" + attributeValue + "'");
        }
        return stringJoiner.toString();
    }

}
