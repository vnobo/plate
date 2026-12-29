package com.plate.boot.commons.utils;

import com.google.common.base.CaseFormat;
import com.google.common.collect.Maps;
import com.plate.boot.commons.base.AuditorProvider;
import com.plate.boot.commons.base.UserAuditor;
import com.plate.boot.commons.exception.JsonException;
import com.plate.boot.commons.exception.JsonPointerException;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.util.ObjectUtils;
import org.springframework.util.ReflectionUtils;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonPointer;
import tools.jackson.databind.JsonNode;

import java.beans.PropertyDescriptor;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.StringJoiner;

/**
 * Utility methods for bean/map conversion, JSON-path extraction, and serialization of
 * {@link UserAuditor} fields on entities.
 * <p>
 * Provides helpers to copy properties between objects, convert a bean into a {@link Map}, serialize
 * a bean to bytes, and resolve a value from a JSON structure by path. It is a Spring {@code @Component}
 * that also exposes a static {@link #USER_AUDITOR_AWARE} hook used to load auditor details by code.
 */
@Log4j2
@Component
public final class BeanUtils implements InitializingBean {

    /**
     * Properties excluded from cache key generation: credentials and audit metadata are never
     * query filters, and including them would leak password hashes into Redis keys.
     */
    private static final Set<String> CACHE_KEY_EXCLUDED_PROPERTIES = Set.of(
            "password", "version", "createdBy", "createdAt", "updatedBy", "updatedAt",
            "loginTime", "extend", "class", "new");

    /**
     * Static reference to the {@link AuditorProvider} instance.
     * Used by {@link #serializeUserAuditor(Object)} to resolve auditor details by code.
     */
    public static AuditorProvider USER_AUDITOR_AWARE;

    private final AuditorProvider auditorAware;

    /**
     * Constructs a new BeanUtils instance with the provided {@link AuditorProvider}.
     *
     * @param auditorProvider the {@link AuditorProvider} instance used to resolve auditor details by code
     */
    public BeanUtils(AuditorProvider auditorProvider) {
        this.auditorAware = auditorProvider;
    }

    /**
     * Converts a JSON node at a specified JSON Path into an object of the provided class type.
     * <p>
     * This method takes a JsonNode, a JSON Path string, and a target class type, then navigates to the
     * JSON node located at the specified path within the input JSON. If the node exists, it is converted
     * into an instance of the target class. If the path does not exist or conversion fails, exceptions are thrown.
     *
     * @param <T>   The type of the object to be returned.
     * @param json  The JsonNode from which to extract data.
     * @param path  A comma-separated string representing the JSON Path to the desired node.
     * @param clazz The class of the type that the JSON node should be converted into.
     * @return An instance of the specified class containing the data from the JSON node at the given path.
     * @throws JsonException If the JSON Pointer path does not exist in the JSON structure,
     *                       or if there is an issue converting the JsonNode to the target class.
     */
    public static <T> T jsonPathToBean(JsonNode json, String path, Class<T> clazz) {
        try {
            String[] paths = StringUtils.commaDelimitedListToStringArray(path);
            StringJoiner pathJoiner = new StringJoiner("/");
            for (String p : paths) {
                pathJoiner.add(p);
            }
            JsonPointer jsonPointer = JsonPointer.valueOf(pathJoiner.toString());
            JsonNode valueNode = json.at(jsonPointer);
            if (valueNode.isMissingNode()) {
                throw JsonPointerException.withError(
                        "Json pointer path error, path: " + pathJoiner,
                        new IllegalArgumentException(pathJoiner + " is not found in the json [" + json + "]")
                );
            }
            return ContextUtils.OBJECT_MAPPER.convertValue(valueNode, clazz);
        } catch (IllegalArgumentException e) {
            throw JsonPointerException.withError("Json pointer covert error", e);
        }
    }

    /**
     * Converts the given object into a byte array using JSON serialization.
     *
     * @param <T>    The type of the object to be serialized.
     * @param object The object instance to be converted into bytes.
     * @return A byte array representing the serialized form of the input object.
     * @throws JsonException If the object cannot be serialized into JSON.
     */
    public static <T> byte[] objectToBytes(T object) {
        try {
            return ContextUtils.OBJECT_MAPPER.writeValueAsBytes(object);
        } catch (JacksonException e) {
            throw JsonException.withError("Json processing exception", e);
        }
    }

    /**
     * Generates a deterministic cache key from non-empty query properties and optional pagination.
     * Sensitive and audit properties are excluded, and the tenant security code is always part of
     * the key so that different tenants never share a cached query result.
     *
     * @param objects query request beans and/or a {@link Pageable}
     * @return a stable string representing the cache key
     */
    public static String cacheKey(Object... objects) {
        StringJoiner keyJoiner = new StringJoiner("&");
        for (var obj : objects) {
            if (obj instanceof Pageable pageable) {
                keyJoiner.add(pageable.getPageNumber() + "_" + pageable.getPageSize());
                for (var sort : pageable.getSort()) {
                    keyJoiner.add(sort.getProperty() + "_" + sort.getDirection().name());
                }
            } else {
                Map<String, Object> objMap = BeanUtils.beanToMap(obj, true);
                if (objMap != null) {
                    objMap.entrySet().stream()
                            .filter(entry -> !CACHE_KEY_EXCLUDED_PROPERTIES.contains(entry.getKey()))
                            .sorted(Map.Entry.comparingByKey())
                            .forEach(entry -> keyJoiner.add(entry.getKey() + "=" + entry.getValue()));
                    keyJoiner.add("tenant=" + objMap.getOrDefault("securityCode", "global"));
                }
            }
        }
        return keyJoiner.toString();
    }

    /**
     * Copies the properties from the source object to a new instance of the specified target class.
     * This method utilizes Spring's BeanUtils to perform the deep copy, allowing for copying nested properties as well.
     *
     * @param <T>    The type of the target class.
     * @param source The source object from which properties are to be copied.
     * @param clazz  The class of the target object to be instantiated and populated with the source's properties.
     * @return A new instance of the target class with properties copied from the source object.
     * @throws IllegalArgumentException If the source is null or the clazz cannot be instantiated.
     */
    public static <T> T copyProperties(Object source, Class<T> clazz) {
        T target = org.springframework.beans.BeanUtils.instantiateClass(clazz);
        BeanUtils.copyProperties(source, target, true);
        return target;
    }

    /**
     * Copies the properties from the source object to the target object.
     *
     * @param source The source object whose properties are to be copied.
     * @param target The target object where the properties from the source will be set.
     */
    public static void copyProperties(Object source, Object target) {
        BeanUtils.copyProperties(source, target, false);
    }

    /**
     * Copies properties from the source object to the target object.
     * Optionally, properties with null values can be ignored during the copy process.
     *
     * @param source          The source object from which properties are to be copied.
     * @param target          The target object to which properties are to be copied.
     * @param ignoreNullValue If true, properties with null values in the source object will not be copied to the target object.
     *                        If false, all properties including those with null values are copied.
     */
    public static void copyProperties(Object source, Object target, boolean ignoreNullValue) {
        Map<String, Object> targetMap = BeanUtils.beanToMap(source);
        String[] nullKeys = new String[0];
        if (ignoreNullValue) {
            nullKeys = Maps.filterEntries(targetMap, entry -> ObjectUtils.isEmpty(entry.getValue()))
                    .keySet().toArray(String[]::new);
        }
        if (nullKeys.length > 0) {
            org.springframework.beans.BeanUtils.copyProperties(source, target, nullKeys);
        } else {
            org.springframework.beans.BeanUtils.copyProperties(source, target);
        }
    }

    /**
     * Converts a JavaBean object into a Map representation.
     *
     * @param <T>  The type of the bean.
     * @param bean The JavaBean object to be converted.
     * @return A Map containing the properties of the JavaBean with keys as String and values as Object.
     * The returned Map reflects the properties of the input bean including any nested beans.
     */
    public static <T> Map<String, Object> beanToMap(T bean) {
        return BeanUtils.beanToMap(bean, false);
    }

    /**
     * Converts a JavaBean object into a Map, with keys representing the property names
     * and values representing the corresponding property values.
     *
     * @param <T>             The type of the bean to convert.
     * @param bean            The JavaBean object to be converted into a Map.
     * @param ignoreNullValue If true, properties with null values will not be included in the Map.
     * @return A Map where each key-value pair corresponds to a property name and its value from the input bean.
     * If ignoreNullValue is true, properties with null values are excluded.
     */
    public static <T> Map<String, Object> beanToMap(T bean, final boolean ignoreNullValue) {
        return BeanUtils.beanToMap(bean, false, ignoreNullValue);
    }

    /**
     * Converts a JavaBean object into a Map, with options to transform field names to snake_case and ignore null values.
     *
     * @param <T>               The type of the bean to convert.
     * @param bean              The JavaBean object to be converted into a Map.
     * @param isToUnderlineCase If true, converts camelCase keys in the Map to snake_case. Defaults to false.
     * @param ignoreNullValue   If true, excludes keys with null values from the resulting Map. Defaults to false.
     * @return A Map representation of the input JavaBean, optionally with keys transformed to snake_case and null values excluded.
     */
    public static <T> Map<String, Object> beanToMap(T bean, final boolean isToUnderlineCase,
                                                    final boolean ignoreNullValue) {
        if (ObjectUtils.isEmpty(bean)) {
            return null;
        }
        Class<?> actualEditable = bean.getClass();
        PropertyDescriptor[] propertyDescriptors = org.springframework.beans.BeanUtils
                .getPropertyDescriptors(actualEditable);
        Map<String, Object> beanMap = Maps.newHashMap();
        for (PropertyDescriptor targetPd : propertyDescriptors) {
            String key = targetPd.getName();
            if (key.equals("class") || key.equals("new")) {
                continue;
            }
            if (isToUnderlineCase) {
                key = CaseFormat.LOWER_CAMEL.to(CaseFormat.LOWER_UNDERSCORE, key);
            }
            var readMethod = targetPd.getReadMethod();
            if (Optional.ofNullable(readMethod).isEmpty()) {
                continue;
            }
            try {
                ReflectionUtils.makeAccessible(readMethod);
                Object value = ReflectionUtils.invokeMethod(readMethod, bean);
                if (ignoreNullValue && ObjectUtils.isEmpty(value)) {
                    continue;
                }
                beanMap.put(key, value);
            } catch (Exception e) {
                log.warn("Error reading property {} from bean: {}", key, e.getMessage());
            }
        }
        return beanMap;
    }

    /**
     * Serializes the {@link UserAuditor} objects contained within the properties of the given input object.
     * This method inspects the object's properties to identify those of type {@link UserAuditor} and applies
     * a serialization process to them. It is designed to work with objects that may contain auditor fields
     * which need to be processed before further operations, such as saving to a database or sending over a network.
     *
     * @param <T>    The generic type of the object whose properties are to be serialized.
     * @param object The object whose properties are to be inspected and potentially serialized.
     * @return A {@link Mono} wrapping the original object after all {@link UserAuditor} properties have been processed.
     * The Mono completes when all processing is finished.
     */
    public static <T> Mono<T> serializeUserAuditor(T object) {
        if (object == null) {
            return Mono.empty();
        }

        PropertyDescriptor[] propertyDescriptors = org.springframework.beans.BeanUtils
                .getPropertyDescriptors(object.getClass());
        var propertyFlux = Flux.fromArray(propertyDescriptors)
                .filter(propertyDescriptor ->
                        propertyDescriptor.getPropertyType() == UserAuditor.class)
                .flatMap(propertyDescriptor ->
                        serializeUserAuditorProperty(object, propertyDescriptor), 2);
        return propertyFlux.then(Mono.just(object));
    }

    /**
     * Handles the property descriptor for an object, particularly focusing on serializing
     * a {@link UserAuditor} within the given object by fetching additional user details
     * and updating the object accordingly.
     *
     * @param <T>                The type of the object containing the property to be handled.
     * @param object             The object whose property described by {@code propertyDescriptor} is to be processed.
     * @param propertyDescriptor The descriptor of the property within {@code object} that refers to a {@link UserAuditor}.
     * @return A {@link Mono} emitting a message indicating success or failure:
     * - If the user auditor is empty, emits a warning message and completes.
     * - If successful in serializing the user auditor, emits a success message and completes.
     * - Emits an error signal if there are issues invoking methods on the property descriptor.
     */
    private static <T> Mono<String> serializeUserAuditorProperty(T object, PropertyDescriptor propertyDescriptor) {
        try {
            var readMethod = propertyDescriptor.getReadMethod();
            var writeMethod = propertyDescriptor.getWriteMethod();

            if (readMethod == null || writeMethod == null) {
                String msg = "Property " + propertyDescriptor.getName() + " is not readable or writable";
                log.warn(msg);
                return Mono.just(msg);
            }

            // Make methods accessible before invoking
            ReflectionUtils.makeAccessible(readMethod);
            ReflectionUtils.makeAccessible(writeMethod);

            UserAuditor userAuditor = (UserAuditor) ReflectionUtils.invokeMethod(readMethod, object);
            if (ObjectUtils.isEmpty(userAuditor)) {
                String msg = "User auditor is empty, No serializable." + propertyDescriptor.getName();
                log.warn(msg);
                return Mono.just(msg);
            }

            return USER_AUDITOR_AWARE.loadByCode(userAuditor.code()).flatMap(user -> {
                ReflectionUtils.invokeMethod(writeMethod, object, user);
                return Mono.just("User auditor serializable success. "
                        + propertyDescriptor.getName());
            }).onErrorResume(throwable -> {
                log.error("Error serializing user auditor for property: {}",
                        propertyDescriptor.getName(), throwable);
                return Mono.just("User auditor serialization failed for property: "
                        + propertyDescriptor.getName());
            });
        } catch (Exception e) {
            log.error("Error accessing property: {}", propertyDescriptor.getName(), e);
            return Mono.just("Error accessing property: " + propertyDescriptor.getName());
        }
    }

    /**
     * Initializes the utils bean by performing necessary setup steps.
     * This method is called after all properties of this bean have been set.
     * It is part of the Spring Framework's InitializingBean interface contract.
     * <p>
     * Logs a message indicating the start of the initialization process for BeanUtils.
     */
    @Override
    public void afterPropertiesSet() {
        log.info("Initializing utils [BeanUtils]...");
        USER_AUDITOR_AWARE = this.auditorAware;
    }
}