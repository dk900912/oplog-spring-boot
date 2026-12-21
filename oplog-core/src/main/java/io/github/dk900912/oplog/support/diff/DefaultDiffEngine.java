package io.github.dk900912.oplog.support.diff;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-dependency JDK 17 native {@link DiffEngine} implementation.
 * <p>
 * Supports POJOs (with inheritance), JDK 17 {@code record}s, {@link Map}s, {@link Collection}s
 * (key-based matching via {@link io.github.dk900912.oplog.annotation.DiffKey} and order-preserving
 * frequency diff for simple values), arrays, cycle detection, {@link java.math.BigDecimal} numeric
 * equality, null/empty equivalence, field masking (including element-wise masking on collections),
 * date formatting, and size truncation.
 *
 * @author dukui
 */
public class DefaultDiffEngine implements DiffEngine {

    private static final Logger logger = LoggerFactory.getLogger(DefaultDiffEngine.class);

    private final ConcurrentHashMap<Class<?>, DiffClassMetadata> metadataCache = new ConcurrentHashMap<>(128);

    @Override
    public List<FieldDiff> diff(@Nullable Object before, @Nullable Object after, DiffOptions options) {
        DiffOptions effectiveOptions = options == null ? DiffOptions.defaults() : options;
        if (!effectiveOptions.enabled()) {
            return Collections.emptyList();
        }
        if (before == null && after == null) {
            return Collections.emptyList();
        }
        if (before == after) {
            logger.warn("Diff skipped because before and after point to the exact same object reference ({}). "
                            + "This often happens when an ORM L1 cache returns the same instance mutated in place.",
                    before.getClass().getName());
            return Collections.emptyList();
        }

        List<FieldDiff> results = new ArrayList<>();
        if (before == null) {
            collectSingleSide(after, "", ChangeType.ADDED, effectiveOptions, results, Collections.newSetFromMap(new IdentityHashMap<>()), 0);
            return results;
        }
        if (after == null) {
            collectSingleSide(before, "", ChangeType.REMOVED, effectiveOptions, results, Collections.newSetFromMap(new IdentityHashMap<>()), 0);
            return results;
        }

        Deque<Object[]> activePairs = new ArrayDeque<>();
        compareValues(before, after, "", "", "", MaskType.NONE, "", effectiveOptions, results, activePairs, 0);
        return results;
    }

    private void compareValues(@Nullable Object before,
                               @Nullable Object after,
                               String path,
                               String fieldName,
                               String displayName,
                               MaskType mask,
                               String dateFormat,
                               DiffOptions options,
                               List<FieldDiff> results,
                               Deque<Object[]> activePairs,
                               int depth) {
        if (before == after) {
            return;
        }
        if (options.treatNullAsEmpty()
                && DiffValueSupport.isEffectivelyEmpty(before)
                && DiffValueSupport.isEffectivelyEmpty(after)) {
            return;
        }
        if (before == null) {
            emitSingleOrScalar(after, path, fieldName, displayName, ChangeType.ADDED, mask, dateFormat, options, results, depth);
            return;
        }
        if (after == null) {
            emitSingleOrScalar(before, path, fieldName, displayName, ChangeType.REMOVED, mask, dateFormat, options, results, depth);
            return;
        }

        if (DiffValueSupport.isValueType(before) || DiffValueSupport.isValueType(after)) {
            if (!DiffValueSupport.valuesEqual(before, after, options.treatNullAsEmpty())) {
                results.add(DiffValueSupport.buildFieldDiff(
                        path, fieldName, displayName, ChangeType.CHANGED, before, after, mask, dateFormat, options));
            }
            return;
        }

        if (before instanceof Map<?, ?> mapBefore && after instanceof Map<?, ?> mapAfter) {
            if (shouldStopRecursing(depth, options)) {
                if (!mapsValueEqual(mapBefore, mapAfter, options.treatNullAsEmpty())) {
                    results.add(DiffValueSupport.buildFieldDiff(
                            path, fieldName, displayName, ChangeType.CHANGED, before, after, mask, dateFormat, options));
                }
                return;
            }
            withCycleGuard(before, after, activePairs, () ->
                    compareMaps(mapBefore, mapAfter, path, options, results, activePairs, depth + 1));
            return;
        }

        boolean beforeIsCol = isCollectionOrArray(before);
        boolean afterIsCol = isCollectionOrArray(after);
        if (beforeIsCol && afterIsCol) {
            List<Object> listBefore = DiffValueSupport.toList(before);
            List<Object> listAfter = DiffValueSupport.toList(after);
            if (shouldStopRecursing(depth, options)) {
                if (!listsValueEqual(listBefore, listAfter, options, activePairs, depth)) {
                    results.add(DiffValueSupport.buildFieldDiff(
                            path, fieldName, displayName, ChangeType.CHANGED, listBefore, listAfter, mask, dateFormat, options));
                }
                return;
            }
            withCycleGuard(before, after, activePairs, () ->
                    compareCollections(listBefore, listAfter, path, fieldName, displayName, mask, dateFormat, options, results, activePairs, depth));
            return;
        }

        if (before.getClass() != after.getClass()) {
            results.add(DiffValueSupport.buildFieldDiff(
                    path, fieldName, displayName, ChangeType.CHANGED, before, after, mask, dateFormat, options));
            return;
        }

        if (DiffValueSupport.isJdkPackage(before.getClass()) || shouldStopRecursing(depth, options)) {
            if (!DiffValueSupport.valuesEqual(before, after, options.treatNullAsEmpty())) {
                results.add(DiffValueSupport.buildFieldDiff(
                        path, fieldName, displayName, ChangeType.CHANGED, before, after, mask, dateFormat, options));
            }
            return;
        }

        withCycleGuard(before, after, activePairs, () ->
                compareObjects(before, after, path, options, results, activePairs, depth));
    }

    private void compareObjects(Object before,
                                Object after,
                                String parentPath,
                                DiffOptions options,
                                List<FieldDiff> results,
                                Deque<Object[]> activePairs,
                                int depth) {
        DiffClassMetadata metadata = getMetadata(before.getClass());
        for (DiffClassMetadata.PropertyMeta prop : metadata.properties()) {
            String fieldPath = parentPath.isEmpty() ? prop.name() : parentPath + "." + prop.name();
            if (prop.ignored() || options.isIgnored(prop.name(), fieldPath)) {
                continue;
            }
            Object beforeVal = prop.read(before);
            Object afterVal = prop.read(after);
            compareValues(beforeVal, afterVal, fieldPath, prop.name(), prop.displayName(),
                    prop.mask(), prop.dateFormat(), options, results, activePairs, depth + 1);
        }
    }

    private void compareMaps(Map<?, ?> before,
                             Map<?, ?> after,
                             String parentPath,
                             DiffOptions options,
                             List<FieldDiff> results,
                             Deque<Object[]> activePairs,
                             int depth) {
        Set<Object> allKeys = new LinkedHashSet<>();
        allKeys.addAll(before.keySet());
        allKeys.addAll(after.keySet());

        int count = 0;
        for (Object key : allKeys) {
            if (count++ >= options.maxCollectionSize()) {
                break;
            }
            String keyName = String.valueOf(key);
            String entryPath = parentPath.isEmpty() ? keyName : parentPath + "." + keyName;
            if (options.isIgnored(keyName, entryPath)) {
                continue;
            }
            boolean inBefore = before.containsKey(key);
            boolean inAfter = after.containsKey(key);
            Object valBefore = before.get(key);
            Object valAfter = after.get(key);

            if (!inBefore) {
                if (options.treatNullAsEmpty() && DiffValueSupport.isEffectivelyEmpty(valAfter)) {
                    continue;
                }
                emitSingleOrScalar(valAfter, entryPath, keyName, keyName, ChangeType.ADDED, MaskType.NONE, "", options, results, depth);
            } else if (!inAfter) {
                if (options.treatNullAsEmpty() && DiffValueSupport.isEffectivelyEmpty(valBefore)) {
                    continue;
                }
                emitSingleOrScalar(valBefore, entryPath, keyName, keyName, ChangeType.REMOVED, MaskType.NONE, "", options, results, depth);
            } else {
                compareValues(valBefore, valAfter, entryPath, keyName, keyName,
                        MaskType.NONE, "", options, results, activePairs, depth);
            }
        }
    }

    private void compareCollections(List<Object> before,
                                    List<Object> after,
                                    String path,
                                    String fieldName,
                                    String displayName,
                                    MaskType mask,
                                    String dateFormat,
                                    DiffOptions options,
                                    List<FieldDiff> results,
                                    Deque<Object[]> activePairs,
                                    int depth) {
        if (before.isEmpty() && after.isEmpty()) {
            return;
        }
        if (areAllSimpleValues(before, after)) {
            compareSimpleCollections(before, after, path, fieldName, displayName, mask, dateFormat, options, results);
            return;
        }

        DiffClassMetadata.PropertyMeta keyProp = findCommonKeyProperty(before, after);
        if (keyProp != null) {
            compareKeyedCollections(before, after, keyProp, path, fieldName, displayName, options, results, activePairs, depth + 1);
            return;
        }

        int max = Math.min(Math.max(before.size(), after.size()), options.maxCollectionSize());
        for (int i = 0; i < max; i++) {
            String elemPath = path + "[" + i + "]";
            String elemLabel = displayName + "[" + i + "]";
            Object b = i < before.size() ? before.get(i) : null;
            Object a = i < after.size() ? after.get(i) : null;
            compareValues(b, a, elemPath, elemPath, elemLabel, mask, dateFormat, options, results, activePairs, depth + 1);
        }
    }

    private void compareSimpleCollections(List<Object> before,
                                          List<Object> after,
                                          String path,
                                          String fieldName,
                                          String displayName,
                                          MaskType mask,
                                          String dateFormat,
                                          DiffOptions options,
                                          List<FieldDiff> results) {
        Map<Object, Integer> afterCounts = new LinkedHashMap<>();
        for (Object item : after) {
            Object key = normalizeSimpleKey(item, options.treatNullAsEmpty());
            afterCounts.merge(key, 1, Integer::sum);
        }

        List<Object> removed = new ArrayList<>();
        for (Object item : before) {
            Object key = normalizeSimpleKey(item, options.treatNullAsEmpty());
            Integer remaining = afterCounts.get(key);
            if (remaining != null && remaining > 0) {
                afterCounts.put(key, remaining - 1);
            } else {
                removed.add(item);
            }
        }

        List<Object> added = new ArrayList<>();
        Map<Object, Integer> beforeCounts = new LinkedHashMap<>();
        for (Object item : before) {
            beforeCounts.merge(normalizeSimpleKey(item, options.treatNullAsEmpty()), 1, Integer::sum);
        }
        for (Object item : after) {
            Object key = normalizeSimpleKey(item, options.treatNullAsEmpty());
            Integer matched = beforeCounts.get(key);
            if (matched != null && matched > 0) {
                beforeCounts.put(key, matched - 1);
            } else {
                added.add(item);
            }
        }

        if (!added.isEmpty()) {
            results.add(DiffValueSupport.buildFieldDiff(
                    path, fieldName, displayName, ChangeType.ADDED, null, added, mask, dateFormat, options));
        }
        if (!removed.isEmpty()) {
            results.add(DiffValueSupport.buildFieldDiff(
                    path, fieldName, displayName, ChangeType.REMOVED, removed, null, mask, dateFormat, options));
        }
    }

    private static final Object EMPTY_SENTINEL = new Object();

    private Object normalizeSimpleKey(@Nullable Object item, boolean treatNullAsEmpty) {
        if (treatNullAsEmpty && DiffValueSupport.isEffectivelyEmpty(item)) {
            return EMPTY_SENTINEL;
        }
        return DiffValueSupport.normalizeKey(item);
    }

    private void compareKeyedCollections(List<Object> before,
                                         List<Object> after,
                                         DiffClassMetadata.PropertyMeta keyProp,
                                         String path,
                                         String fieldName,
                                         String displayName,
                                         DiffOptions options,
                                         List<FieldDiff> results,
                                         Deque<Object[]> activePairs,
                                         int depth) {
        Map<Object, Object> beforeMap = indexByKey(before, keyProp);
        Map<Object, Object> afterMap = indexByKey(after, keyProp);
        if (beforeMap == null || afterMap == null) {
            List<Object> safeBefore = sanitizeCollectionFallback(before, options, Collections.newSetFromMap(new IdentityHashMap<>()), depth);
            List<Object> safeAfter = sanitizeCollectionFallback(after, options, Collections.newSetFromMap(new IdentityHashMap<>()), depth);
            results.add(DiffValueSupport.buildFieldDiff(
                    path, fieldName, displayName, ChangeType.CHANGED, safeBefore, safeAfter, MaskType.NONE, "", options));
            return;
        }

        Set<Object> allKeys = new LinkedHashSet<>();
        allKeys.addAll(beforeMap.keySet());
        allKeys.addAll(afterMap.keySet());

        int count = 0;
        for (Object key : allKeys) {
            if (count++ >= options.maxCollectionSize()) {
                break;
            }
            String keyText = DiffValueSupport.formatKey(key);
            String elemPath = path + "[" + keyProp.name() + "=" + keyText + "]";
            String elemLabel = displayName + "[" + keyProp.name() + "=" + keyText + "]";
            Object b = beforeMap.get(key);
            Object a = afterMap.get(key);
            if (b == null) {
                emitSingleOrScalar(a, elemPath, elemPath, elemLabel, ChangeType.ADDED, MaskType.NONE, "", options, results, depth);
            } else if (a == null) {
                emitSingleOrScalar(b, elemPath, elemPath, elemLabel, ChangeType.REMOVED, MaskType.NONE, "", options, results, depth);
            } else {
                compareValues(b, a, elemPath, elemPath, elemLabel, MaskType.NONE, "", options, results, activePairs, depth);
            }
        }
    }

    private void collectSingleSide(Object value,
                                   String parentPath,
                                   ChangeType changeType,
                                   DiffOptions options,
                                   List<FieldDiff> results,
                                   Set<Object> visited,
                                   int depth) {
        if (DiffValueSupport.isValueType(value) || isCollectionOrArray(value) || value instanceof Map<?, ?>
                || DiffValueSupport.isJdkPackage(value.getClass())) {
            if (!options.treatNullAsEmpty() || !DiffValueSupport.isEffectivelyEmpty(value)) {
                Object before = changeType == ChangeType.REMOVED ? value : null;
                Object after = changeType == ChangeType.ADDED ? value : null;
                results.add(DiffValueSupport.buildFieldDiff(
                        parentPath, parentPath, parentPath, changeType, before, after, MaskType.NONE, "", options));
            }
            return;
        }
        if (!visited.add(value)) {
            return;
        }
        try {
            DiffClassMetadata metadata = getMetadata(value.getClass());
            for (DiffClassMetadata.PropertyMeta prop : metadata.properties()) {
                String fieldPath = parentPath.isEmpty() ? prop.name() : parentPath + "." + prop.name();
                if (prop.ignored() || options.isIgnored(prop.name(), fieldPath)) {
                    continue;
                }
                Object propVal = prop.read(value);
                if (propVal == null) {
                    continue;
                }
                if (options.treatNullAsEmpty() && DiffValueSupport.isEffectivelyEmpty(propVal)) {
                    continue;
                }
                if (!shouldStopRecursing(depth + 1, options)
                        && !DiffValueSupport.isValueType(propVal)
                        && !isCollectionOrArray(propVal)
                        && !(propVal instanceof Map<?, ?>)
                        && !DiffValueSupport.isJdkPackage(propVal.getClass())) {
                    collectSingleSide(propVal, fieldPath, changeType, options, results, visited, depth + 1);
                } else {
                    Object before = changeType == ChangeType.REMOVED ? propVal : null;
                    Object after = changeType == ChangeType.ADDED ? propVal : null;
                    results.add(DiffValueSupport.buildFieldDiff(
                            fieldPath, prop.name(), prop.displayName(), changeType,
                            before, after, prop.mask(), prop.dateFormat(), options));
                }
            }
        } finally {
            visited.remove(value);
        }
    }

    private void emitSingleOrScalar(@Nullable Object value,
                                    String path,
                                    String fieldName,
                                    String displayName,
                                    ChangeType changeType,
                                    MaskType mask,
                                    String dateFormat,
                                    DiffOptions options,
                                    List<FieldDiff> results,
                                    int depth) {
        if (value != null
                && !shouldStopRecursing(depth, options)
                && !DiffValueSupport.isValueType(value)
                && !isCollectionOrArray(value)
                && !(value instanceof Map<?, ?>)
                && !DiffValueSupport.isJdkPackage(value.getClass())) {
            collectSingleSide(value, path, changeType, options, results,
                    Collections.newSetFromMap(new IdentityHashMap<>()), depth);
            return;
        }
        Object before = changeType == ChangeType.REMOVED ? value : null;
        Object after = changeType == ChangeType.ADDED ? value : null;
        results.add(DiffValueSupport.buildFieldDiff(
                path, fieldName, displayName, changeType, before, after, mask, dateFormat, options));
    }

    private boolean shouldStopRecursing(int depth, DiffOptions options) {
        if (options.mode() == DiffMode.TOP_LEVEL) {
            return depth >= 1;
        }
        return depth >= options.maxDepth();
    }

    private void withCycleGuard(Object before, Object after, Deque<Object[]> activePairs, Runnable action) {
        for (Object[] pair : activePairs) {
            if (pair[0] == before && pair[1] == after) {
                return;
            }
        }
        activePairs.push(new Object[]{before, after});
        try {
            action.run();
        } finally {
            activePairs.pop();
        }
    }

    private DiffClassMetadata getMetadata(Class<?> type) {
        return metadataCache.computeIfAbsent(type, DiffClassMetadata::introspect);
    }

    private boolean isCollectionOrArray(Object value) {
        return value instanceof Collection<?> || value.getClass().isArray();
    }

    private boolean areAllSimpleValues(List<Object> before, List<Object> after) {
        for (Object item : before) {
            if (item != null && !DiffValueSupport.isValueType(item)) {
                return false;
            }
        }
        for (Object item : after) {
            if (item != null && !DiffValueSupport.isValueType(item)) {
                return false;
            }
        }
        return true;
    }

    private boolean mapsValueEqual(Map<?, ?> a, Map<?, ?> b, boolean treatNullAsEmpty) {
        Set<Object> allKeys = new LinkedHashSet<>();
        allKeys.addAll(a.keySet());
        allKeys.addAll(b.keySet());
        for (Object key : allKeys) {
            boolean inA = a.containsKey(key);
            boolean inB = b.containsKey(key);
            Object va = a.get(key);
            Object vb = b.get(key);
            if (inA != inB) {
                if (treatNullAsEmpty && DiffValueSupport.isEffectivelyEmpty(inA ? va : vb)) {
                    continue;
                }
                return false;
            }
            if (!DiffValueSupport.valuesEqual(va, vb, treatNullAsEmpty)) {
                return false;
            }
        }
        return true;
    }

    private List<Object> sanitizeCollectionFallback(List<Object> items, DiffOptions options, Set<Object> visited, int depth) {
        int limit = Math.min(items.size(), options.maxCollectionSize());
        List<Object> out = new ArrayList<>(limit + 1);
        for (int i = 0; i < limit; i++) {
            out.add(sanitizeObjectForFallback(items.get(i), options, visited, depth));
        }
        if (items.size() > limit) {
            out.add("...(" + (items.size() - limit) + " more)");
        }
        return out;
    }

    @Nullable
    private Object sanitizeObjectForFallback(@Nullable Object value, DiffOptions options, Set<Object> visited, int depth) {
        if (value == null || DiffValueSupport.isValueType(value) || DiffValueSupport.isJdkPackage(value.getClass())) {
            return DiffValueSupport.sanitize(value, MaskType.NONE, options);
        }
        if (depth >= options.maxDepth() || !visited.add(value)) {
            return value.getClass().getSimpleName();
        }
        try {
            if (isCollectionOrArray(value)) {
                return sanitizeCollectionFallback(DiffValueSupport.toList(value), options, visited, depth + 1);
            }
            if (value instanceof Map<?, ?> map) {
                Map<Object, Object> clean = new LinkedHashMap<>();
                int count = 0;
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (count++ >= options.maxCollectionSize()) {
                        break;
                    }
                    clean.put(entry.getKey(), sanitizeObjectForFallback(entry.getValue(), options, visited, depth + 1));
                }
                return clean;
            }
            DiffClassMetadata metadata = getMetadata(value.getClass());
            Map<String, Object> fields = new LinkedHashMap<>();
            for (DiffClassMetadata.PropertyMeta prop : metadata.properties()) {
                if (prop.ignored() || options.ignoreFields().contains(prop.name())) {
                    continue;
                }
                Object propVal = prop.read(value);
                if (prop.mask() != null && prop.mask() != MaskType.NONE) {
                    fields.put(prop.name(), DiffValueSupport.sanitize(propVal, prop.mask(), options));
                } else {
                    fields.put(prop.name(), sanitizeObjectForFallback(propVal, options, visited, depth + 1));
                }
            }
            return fields;
        } finally {
            visited.remove(value);
        }
    }

    private boolean listsValueEqual(List<Object> a, List<Object> b, DiffOptions options, Deque<Object[]> activePairs, int depth) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            Object va = a.get(i);
            Object vb = b.get(i);
            if (va == vb) {
                continue;
            }
            if (DiffValueSupport.valuesEqual(va, vb, options.treatNullAsEmpty())) {
                continue;
            }
            if (va == null || vb == null || DiffValueSupport.isValueType(va) || DiffValueSupport.isValueType(vb)) {
                return false;
            }
            if (va.getClass() == vb.getClass() && !DiffValueSupport.isJdkPackage(va.getClass())
                    && !isCollectionOrArray(va) && !(va instanceof Map<?, ?>)) {
                List<FieldDiff> nested = new ArrayList<>();
                DiffOptions structuralOptions = DiffOptions.builder()
                        .enabled(true)
                        .mode(DiffMode.NESTED_PATH)
                        .treatNullAsEmpty(options.treatNullAsEmpty())
                        .ignoreFields(options.ignoreFields())
                        .maxDepth(Math.max(options.maxDepth(), depth + 2))
                        .maxStringLength(options.maxStringLength())
                        .maxCollectionSize(options.maxCollectionSize())
                        .build();
                withCycleGuard(va, vb, activePairs, () ->
                        compareObjects(va, vb, "", structuralOptions, nested, activePairs, depth));
                if (!nested.isEmpty()) {
                    return false;
                }
                continue;
            }
            return false;
        }
        return true;
    }

    private DiffClassMetadata.@Nullable PropertyMeta findCommonKeyProperty(List<Object> before, List<Object> after) {
        Class<?> commonClass = null;
        for (Object item : before) {
            if (item != null) {
                if (commonClass == null) {
                    commonClass = item.getClass();
                } else if (commonClass != item.getClass()) {
                    return null;
                }
            }
        }
        for (Object item : after) {
            if (item != null) {
                if (commonClass == null) {
                    commonClass = item.getClass();
                } else if (commonClass != item.getClass()) {
                    return null;
                }
            }
        }
        if (commonClass == null || DiffValueSupport.isValueClass(commonClass) || DiffValueSupport.isJdkPackage(commonClass)) {
            return null;
        }
        return getMetadata(commonClass).keyProperty();
    }

    @Nullable
    private Map<Object, Object> indexByKey(List<Object> items, DiffClassMetadata.PropertyMeta keyProp) {
        Map<Object, Object> map = new LinkedHashMap<>();
        for (Object item : items) {
            if (item == null) {
                return null;
            }
            Object rawKey = keyProp.read(item);
            if (rawKey == null) {
                return null;
            }
            Object key = DiffValueSupport.normalizeKey(rawKey);
            if (map.putIfAbsent(key, item) != null) {
                return null;
            }
        }
        return map;
    }
}
