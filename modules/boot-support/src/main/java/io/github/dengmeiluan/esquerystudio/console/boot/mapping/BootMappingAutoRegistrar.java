/*
 * Copyright 2026 Meiluan Deng
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.dengmeiluan.esquerystudio.console.boot.mapping;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.dengmeiluan.esquerystudio.console.core.EsIndexAdmin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.core.env.Environment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.MetadataReader;
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * boot-support 的 {@code @Document} 映射自动登记（完整控制台同名能力的宿主形态基线）。
 *
 * <p>不依赖 {@code spring-data-elasticsearch} 的编译期 API：扫描/推导全部基于注解名与反射，
 * 因此同一份字节码可跑 Spring Data ES 4.x（Boot 2.7）与 5.x/6.x（Boot 3/4）。</p>
 *
 * <p>能力边界（初版）：常用 {@code @Field} 类型、text/keyword analyzer、date format、
 * normalizer、index/store、object/nested 子字段；{@code @MultiField}、{@code @Mapping(mappingPath)}
 * 等高级形态可后续补。冲突不覆盖，按 {@code USE_ADHOC_REBUILD} 记录并保留现状。</p>
 */
public class BootMappingAutoRegistrar implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootMappingAutoRegistrar.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DOCUMENT = "org.springframework.data.elasticsearch.annotations.Document";
    private static final String FIELD = "org.springframework.data.elasticsearch.annotations.Field";
    private static final String MAPPING = "org.springframework.data.elasticsearch.annotations.Mapping";

    private final EsIndexAdmin admin;
    private final BeanFactory beanFactory;
    private final Environment environment;
    private final String mode;
    private final String configuredPackages;

    public BootMappingAutoRegistrar(EsIndexAdmin admin, BeanFactory beanFactory,
                                    Environment environment, String mode, String configuredPackages) {
        this.admin = admin;
        this.beanFactory = beanFactory;
        this.environment = environment;
        this.mode = mode == null ? "startup" : mode.trim().toLowerCase(Locale.ROOT);
        this.configuredPackages = configuredPackages;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!"startup".equals(mode)) {
            return;
        }
        List<Class<?>> entities;
        try {
            entities = scanEntities();
        } catch (Exception e) {
            log.warn("[MappingReconcile] scan failed, skip auto-register", e);
            return;
        }
        if (entities.isEmpty()) {
            log.debug("[MappingReconcile] no @Document entity found; auto-register skipped");
            return;
        }
        for (Class<?> entity : entities) {
            try {
                reconcile(entity);
            } catch (Exception e) {
                log.warn("[MappingReconcile] indexKey={} status=FAILED_ES",
                        entity.getName(), e);
            }
        }
    }

    /** 启动自动登记的一次性入口（也供测试直接调用，避免依赖 ApplicationRunner 排序）。 */
    public List<Map<String, Object>> reconcileAll() throws Exception {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Class<?> entity : scanEntities()) {
            out.add(reconcile(entity));
        }
        return out;
    }

    private Map<String, Object> reconcile(Class<?> entity) throws Exception {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("entity", entity.getName());
        String index = resolveIndexName(entity);
        if (index == null || index.trim().isEmpty()) {
            result.put("status", "NO_INDEX_NAME");
            return result;
        }
        result.put("index", index);
        Map<String, Object> mapping = deriveMapping(entity);
        if (mapping == null || ((Map<?, ?>) mapping.get("properties")).isEmpty()) {
            result.put("status", "NO_MAPPING");
            return result;
        }
        boolean createIndex = createIndex(entity);
        if (!admin.indexExists(index)) {
            if (!createIndex) {
                result.put("status", "MISSING_INDEX");
                log.info("[MappingReconcile] indexKey={} index={} status=MISSING_INDEX (createIndex=false)",
                        entity.getSimpleName(), index);
                return result;
            }
            admin.createIndex(index, null, JSON.writeValueAsString(mapping));
            result.put("status", "CREATED");
            log.info("[MappingReconcile] indexKey={} index={} status=CREATED",
                    entity.getSimpleName(), index);
            return result;
        }
        Map<String, Object> existing = readMapping(index);
        Map<String, Object> additions = new LinkedHashMap<>();
        List<String> conflicts = new ArrayList<>();
        diff((Map<String, Object>) mapping.get("properties"),
                existing == null ? Collections.<String, Object>emptyMap()
                        : (Map<String, Object>) existing.get("properties"),
                "", additions, conflicts);
        result.put("added", additions.size());
        result.put("conflicts", conflicts);
        if (!conflicts.isEmpty()) {
            result.put("status", "CONFLICT");
            log.warn("[MappingReconcile] indexKey={} index={} status=CONFLICT action=USE_ADHOC_REBUILD conflicts={}",
                    entity.getSimpleName(), index, conflicts);
        } else if (!additions.isEmpty()) {
            admin.putMapping(index, "{\"properties\":" + JSON.writeValueAsString(additions) + "}");
            result.put("status", "UPDATED");
            log.info("[MappingReconcile] indexKey={} index={} status=UPDATED added={}",
                    entity.getSimpleName(), index, additions.size());
        } else {
            result.put("status", "NO_CHANGE");
            log.info("[MappingReconcile] indexKey={} index={} status=NO_CHANGE",
                    entity.getSimpleName(), index);
        }
        return result;
    }

    // ------------------------------------------------------------------ scan / derive

    List<Class<?>> scanEntities() throws Exception {
        Set<String> packages = new LinkedHashSet<>();
        if (configuredPackages != null && !configuredPackages.trim().isEmpty()) {
            packages.addAll(Arrays.asList(configuredPackages.split("\\s*,\\s*")));
        } else {
            try {
                packages.addAll(AutoConfigurationPackages.get(beanFactory));
            } catch (Exception e) {
                log.debug("[MappingReconcile] no AutoConfigurationPackages: {}", e.getMessage());
            }
        }
        if (packages.isEmpty()) {
            return Collections.emptyList();
        }
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        SimpleMetadataReaderFactory readers = new SimpleMetadataReaderFactory();
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = getClass().getClassLoader();
        }
        Set<Class<?>> out = new LinkedHashSet<>();
        for (String pkg : packages) {
            String pattern = "classpath*:" + pkg.replace('.', '/') + "/**/*.class";
            for (Resource resource : resolver.getResources(pattern)) {
                try {
                    MetadataReader reader = readers.getMetadataReader(resource);
                    if (!reader.getAnnotationMetadata().getAnnotationTypes().contains(DOCUMENT)) {
                        continue;
                    }
                    out.add(Class.forName(reader.getClassMetadata().getClassName(), false, loader));
                } catch (Exception e) {
                    log.debug("[MappingReconcile] skip unreadable class {}: {}", resource, e.getMessage());
                }
            }
        }
        return new ArrayList<>(out);
    }

    Map<String, Object> deriveMapping(Class<?> entity) throws Exception {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (Field field : allFields(entity)) {
            if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) {
                continue;
            }
            Annotation annotation = annotation(field, FIELD);
            if (annotation == null) {
                continue;
            }
            String name = stringAttr(annotation, "name");
            if (name == null || name.isEmpty()) {
                name = field.getName();
            }
            properties.put(name, fieldMapping(annotation, field.getType()));
        }
        Map<String, Object> mapping = new LinkedHashMap<>();
        mapping.put("properties", properties);
        return mapping;
    }

    private Map<String, Object> fieldMapping(Annotation annotation, Class<?> javaType) throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        String type = esType(stringAttr(annotation, "type"), javaType);
        out.put("type", type);
        if ("text".equals(type)) {
            putIfText(out, "analyzer", stringAttr(annotation, "analyzer"));
            putIfText(out, "search_analyzer", stringAttr(annotation, "searchAnalyzer"));
        }
        if ("keyword".equals(type)) {
            putIfText(out, "normalizer", stringAttr(annotation, "normalizer"));
            int ignoreAbove = intAttr(annotation, "ignoreAbove");
            if (ignoreAbove > 0) {
                out.put("ignore_above", ignoreAbove);
            }
        }
        if ("date".equals(type)) {
            Object format = attr(annotation, "format");
            if (format instanceof Object[]) {
                List<String> names = new ArrayList<>();
                for (Object f : (Object[]) format) {
                    if (f != null) names.add(String.valueOf(f));
                }
                if (!names.isEmpty()) {
                    out.put("format", String.join("||", names));
                }
            } else if (format != null && !"none".equals(String.valueOf(format))) {
                out.put("format", String.valueOf(format));
            }
        }
        if (!booleanAttr(annotation, "index", true)) {
            out.put("index", false);
        }
        if (booleanAttr(annotation, "store", false)) {
            out.put("store", true);
        }
        if ("object".equals(type) || "nested".equals(type)) {
            Map<String, Object> props = new LinkedHashMap<>();
            for (Field field : allFields(javaType)) {
                if (Modifier.isStatic(field.getModifiers()) || Modifier.isTransient(field.getModifiers())) {
                    continue;
                }
                Annotation nested = annotation(field, FIELD);
                if (nested == null) {
                    continue;
                }
                String n = stringAttr(nested, "name");
                if (n == null || n.isEmpty()) n = field.getName();
                props.put(n, fieldMapping(nested, field.getType()));
            }
            out.put("properties", props);
        }
        return out;
    }

    private String esType(String fieldType, Class<?> javaType) {
        String type = fieldType == null ? "Auto" : fieldType.toUpperCase(Locale.ROOT);
        switch (type) {
            case "TEXT": return "text";
            case "KEYWORD": return "keyword";
            case "LONG": return "long";
            case "INTEGER": return "integer";
            case "SHORT": return "short";
            case "BYTE": return "byte";
            case "DOUBLE": return "double";
            case "FLOAT": return "float";
            case "HALF_FLOAT": return "half_float";
            case "SCALED_FLOAT": return "scaled_float";
            case "DATE": return "date";
            case "BOOLEAN": return "boolean";
            case "OBJECT": return "object";
            case "NESTED": return "nested";
            case "IP": return "ip";
            case "BINARY": return "binary";
            case "GEO_POINT": return "geo_point";
            case "DENSE_VECTOR": return "dense_vector";
            case "SEARCH_AS_YOU_TYPE": return "search_as_you_type";
            case "COMPLETION": return "completion";
            case "RANK_FEATURE": return "rank_feature";
            case "AUTO":
            default:
                return inferType(javaType);
        }
    }

    private static String inferType(Class<?> t) {
        if (t == String.class || t == char.class || t == Character.class) return "keyword";
        if (t == long.class || t == Long.class) return "long";
        if (t == int.class || t == Integer.class) return "integer";
        if (t == short.class || t == Short.class) return "short";
        if (t == byte.class || t == Byte.class) return "byte";
        if (t == double.class || t == Double.class) return "double";
        if (t == float.class || t == Float.class) return "float";
        if (t == boolean.class || t == Boolean.class) return "boolean";
        if (java.util.Date.class.isAssignableFrom(t) || t.getName().startsWith("java.time.")) return "date";
        return "object";
    }

    // ------------------------------------------------------------------ reconcile

    @SuppressWarnings("unchecked")
    private Map<String, Object> readMapping(String index) throws Exception {
        String json = admin.getMapping(index);
        if (json == null || json.trim().isEmpty()) return null;
        return JSON.readValue(json, Map.class);
    }

    @SuppressWarnings("unchecked")
    private void diff(Map<String, Object> desired, Map<String, Object> existing, String prefix,
                      Map<String, Object> additions, List<String> conflicts) {
        if (desired == null) return;
        if (existing == null) existing = Collections.emptyMap();
        for (Map.Entry<String, Object> entry : desired.entrySet()) {
            String key = entry.getKey();
            Object d = entry.getValue();
            if (!(d instanceof Map)) continue;
            Map<String, Object> dm = (Map<String, Object>) d;
            Object e = existing.get(key);
            if (!(e instanceof Map)) {
                additions.put(key, dm);
                continue;
            }
            Map<String, Object> em = (Map<String, Object>) e;
            Object dtype = dm.get("type");
            Object etype = em.get("type");
            if (dtype != null && etype != null && !String.valueOf(dtype).equals(String.valueOf(etype))) {
                conflicts.add(prefix + key + " type " + etype + " -> " + dtype);
                continue;
            }
            if (dm.get("properties") instanceof Map) {
                Map<String, Object> addSub = new LinkedHashMap<>();
                Object ep = em.get("properties");
                diff((Map<String, Object>) dm.get("properties"),
                        ep instanceof Map ? (Map<String, Object>) ep : Collections.<String, Object>emptyMap(),
                        prefix + key + ".", addSub, conflicts);
                if (!addSub.isEmpty()) {
                    Map<String, Object> add = new LinkedHashMap<>();
                    add.put("properties", addSub);
                    additions.put(key, add);
                }
            } else {
                for (String attr : new String[]{"analyzer", "search_analyzer", "normalizer", "format"}) {
                    Object dv = dm.get(attr);
                    Object ev = em.get(attr);
                    if (dv != null && ev != null && !String.valueOf(dv).equals(String.valueOf(ev))) {
                        conflicts.add(prefix + key + " " + attr + " " + ev + " -> " + dv);
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ annotation helpers

    private String resolveIndexName(Class<?> entity) throws Exception {
        Annotation doc = annotation(entity, DOCUMENT);
        if (doc == null) return null;
        String index = stringAttr(doc, "indexName");
        if (index == null) return null;
        // 支持 ${property} 占位符；SpEL 由完整控制台处理，boot-support 初版不猜测。
        int start;
        while ((start = index.indexOf("${")) >= 0) {
            int end = index.indexOf('}', start + 2);
            if (end < 0) break;
            String key = index.substring(start + 2, end);
            String value = environment == null ? null : environment.getProperty(key);
            index = index.substring(0, start) + (value == null ? "" : value) + index.substring(end + 1);
        }
        return index;
    }

    private boolean createIndex(Class<?> entity) throws Exception {
        Annotation doc = annotation(entity, DOCUMENT);
        return doc == null || booleanAttr(doc, "createIndex", true);
    }

    private static List<Field> allFields(Class<?> type) {
        List<Field> fields = new ArrayList<>();
        Class<?> current = type;
        while (current != null && current != Object.class) {
            Collections.addAll(fields, current.getDeclaredFields());
            current = current.getSuperclass();
        }
        return fields;
    }

    private static Annotation annotation(java.lang.reflect.AnnotatedElement element, String name) {
        for (Annotation annotation : element.getAnnotations()) {
            if (annotation.annotationType().getName().equals(name)) {
                return annotation;
            }
        }
        return null;
    }

    private static Object attr(Annotation annotation, String name) throws Exception {
        return annotation.annotationType().getMethod(name).invoke(annotation);
    }

    private static String stringAttr(Annotation annotation, String name) throws Exception {
        Object value = attr(annotation, name);
        return value == null ? "" : String.valueOf(value);
    }

    private static int intAttr(Annotation annotation, String name) throws Exception {
        Object value = attr(annotation, name);
        return value instanceof Number ? ((Number) value).intValue() : -1;
    }

    private static boolean booleanAttr(Annotation annotation, String name, boolean fallback) throws Exception {
        Object value = attr(annotation, name);
        return value instanceof Boolean ? (Boolean) value : fallback;
    }

    private static void putIfText(Map<String, Object> out, String key, String value) {
        if (value != null && !value.isEmpty()) {
            out.put(key, value);
        }
    }
}
