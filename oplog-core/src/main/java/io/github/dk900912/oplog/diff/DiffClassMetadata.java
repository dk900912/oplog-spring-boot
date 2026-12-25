package io.github.dk900912.oplog.diff;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.annotation.Annotation;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cached reflection metadata for a POJO or JDK 17 {@code record} class.
 *
 * @author dukui
 */
final class DiffClassMetadata {

    private static final Logger logger = LoggerFactory.getLogger(DiffClassMetadata.class);

    private final List<PropertyMeta> properties;
    @Nullable
    private final PropertyMeta keyProperty;

    private DiffClassMetadata(List<PropertyMeta> properties, @Nullable PropertyMeta keyProperty) {
        this.properties = properties;
        this.keyProperty = keyProperty;
    }

    static DiffClassMetadata introspect(Class<?> type) {
        List<PropertyMeta> raw = type.isRecord()
                ? introspectRecord(type)
                : introspectPojo(type);

        raw.sort(Comparator.comparingInt(PropertyMeta::order)
                .thenComparingInt(PropertyMeta::declarationIndex));

        PropertyMeta key = null;
        for (PropertyMeta meta : raw) {
            if (meta.isKey()) {
                key = meta;
                break;
            }
        }
        return new DiffClassMetadata(Collections.unmodifiableList(raw), key);
    }

    private static List<PropertyMeta> introspectRecord(Class<?> type) {
        RecordComponent[] components = type.getRecordComponents();
        List<PropertyMeta> result = new ArrayList<>(components.length);
        for (int i = 0; i < components.length; i++) {
            RecordComponent component = components[i];
            String name = component.getName();
            Method accessor = component.getAccessor();
            Field backingField = findDeclaredField(type, name);

            DiffField diffField = findAnnotation(DiffField.class, component, accessor, backingField);
            boolean ignored = findAnnotation(DiffIgnore.class, component, accessor, backingField) != null
                    || (diffField != null && diffField.ignore());
            boolean isKey = findAnnotation(DiffKey.class, component, accessor, backingField) != null;

            Method usableAccessor = null;
            if (!ignored) {
                if (tryMakeAccessible(accessor, accessor.getDeclaringClass(), accessor.getModifiers())) {
                    usableAccessor = accessor;
                } else {
                    logger.warn("Skipping inaccessible record component '{}' on {} (expose public record or open module)",
                            name, type.getName());
                }
            }
            boolean effectiveIgnored = ignored || usableAccessor == null;
            boolean effectiveIsKey = !effectiveIgnored && isKey;

            String displayName = (diffField != null && !diffField.name().isEmpty()) ? diffField.name() : name;
            int order = diffField == null ? Integer.MAX_VALUE : diffField.order();
            MaskType mask = diffField == null ? MaskType.NONE : diffField.mask();
            String maskName = diffField == null ? "" : diffField.maskName();
            String dateFormat = diffField == null ? "" : diffField.dateFormat();

            result.add(new PropertyMeta(
                    name, displayName, order, i, effectiveIgnored, effectiveIsKey, mask, maskName, dateFormat, usableAccessor, null));
        }
        return result;
    }

    private static List<PropertyMeta> introspectPojo(Class<?> type) {
        List<Class<?>> hierarchy = new ArrayList<>();
        Class<?> current = type;
        while (current != null && current != Object.class) {
            hierarchy.add(current);
            current = current.getSuperclass();
        }
        Collections.reverse(hierarchy);

        Map<String, PropertyMeta> byName = new LinkedHashMap<>();
        int index = 0;
        for (Class<?> clazz : hierarchy) {
            for (Field field : clazz.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers) || field.isSynthetic()) {
                    continue;
                }
                String name = field.getName();
                Method getter = findGetter(clazz, name, field.getType());

                DiffField diffField = findAnnotation(DiffField.class, field, getter);
                boolean ignored = findAnnotation(DiffIgnore.class, field, getter) != null
                        || (diffField != null && diffField.ignore());
                boolean isKey = findAnnotation(DiffKey.class, field, getter) != null;

                Method usableGetter = null;
                Field usableField = null;
                if (!ignored) {
                    if (getter != null && tryMakeAccessible(getter, getter.getDeclaringClass(), getter.getModifiers())) {
                        usableGetter = getter;
                    } else if (tryMakeAccessible(field, clazz, modifiers)) {
                        usableField = field;
                    } else {
                        logger.warn("Skipping inaccessible property '{}' on {} (add public getter or open module)",
                                name, clazz.getName());
                    }
                }
                boolean effectiveIgnored = ignored || (usableGetter == null && usableField == null);
                boolean effectiveIsKey = !effectiveIgnored && isKey;

                String displayName = (diffField != null && !diffField.name().isEmpty()) ? diffField.name() : name;
                int order = diffField == null ? Integer.MAX_VALUE : diffField.order();
                MaskType mask = diffField == null ? MaskType.NONE : diffField.mask();
                String maskName = diffField == null ? "" : diffField.maskName();
                String dateFormat = diffField == null ? "" : diffField.dateFormat();

                byName.put(name, new PropertyMeta(
                        name, displayName, order, index++, effectiveIgnored, effectiveIsKey,
                        mask, maskName, dateFormat, usableGetter, usableField));
            }
        }
        return new ArrayList<>(byName.values());
    }

    private static boolean tryMakeAccessible(AccessibleObject member, Class<?> declaringClass, int modifiers) {
        if (Modifier.isPublic(declaringClass.getModifiers()) && Modifier.isPublic(modifiers)) {
            return true;
        }
        return member.trySetAccessible();
    }

    @Nullable
    private static Field findDeclaredField(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException ignored) {
            return null;
        }
    }

    @Nullable
    private static Method findGetter(Class<?> type, String fieldName, Class<?> fieldType) {
        String capitalized = Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
        Method getter = findNoArgMethod(type, "get" + capitalized);
        if (getter == null && (fieldType == boolean.class || fieldType == Boolean.class)) {
            getter = findNoArgMethod(type, "is" + capitalized);
        }
        return getter;
    }

    @Nullable
    private static Method findNoArgMethod(Class<?> type, String name) {
        try {
            Method m = type.getDeclaredMethod(name);
            if (!Modifier.isStatic(m.getModifiers()) && m.getReturnType() != void.class) {
                return m;
            }
        } catch (NoSuchMethodException ignored) {
            // Fall back to direct field access.
        }
        return null;
    }

    @Nullable
    private static <A extends Annotation> A findAnnotation(Class<A> annotationType, AnnotatedElement... elements) {
        for (AnnotatedElement element : elements) {
            if (element != null) {
                A annotation = element.getAnnotation(annotationType);
                if (annotation != null) {
                    return annotation;
                }
            }
        }
        return null;
    }

    List<PropertyMeta> properties() {
        return properties;
    }

    @Nullable
    PropertyMeta keyProperty() {
        return keyProperty;
    }

    record PropertyMeta(
            String name,
            String displayName,
            int order,
            int declarationIndex,
            boolean ignored,
            boolean isKey,
            MaskType mask,
            String maskName,
            String dateFormat,
            @Nullable Method getter,
            @Nullable Field field
    ) {
        @Nullable
        Object read(Object target) {
            try {
                if (getter != null) {
                    return getter.invoke(target);
                }
                if (field != null) {
                    return field.get(target);
                }
                return null;
            } catch (Exception ex) {
                throw new IllegalStateException(
                        "Failed to read property '" + name + "' from " + target.getClass().getName(), ex);
            }
        }
    }
}
