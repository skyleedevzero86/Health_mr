package com.sleekydz86.core.security.masking.service;

import com.sleekydz86.core.security.encryption.UnreadableValue;
import com.sleekydz86.core.security.masking.annotation.Sensitive;
import com.sleekydz86.core.security.masking.util.DataMaskingUtil;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.sleekydz86.core.security.masking.annotation.Sensitive.MaskingType.*;

@Service
public class DataMaskingService {

    public Object maskCopy(Object body, Set<String> roles) {
        return maskCopy(body, roles, 0);
    }

    private Object maskCopy(Object body, Set<String> roles, int depth) {
        if (body == null || depth > 6) {
            return body;
        }
        if (body instanceof Page<?> page) {
            List<Object> masked = new ArrayList<>();
            boolean changed = false;
            for (Object item : page.getContent()) {
                Object maskedItem = maskCopy(item, roles, depth + 1);
                changed |= maskedItem != item;
                masked.add(maskedItem);
            }
            return changed ? new PageImpl<>(masked, page.getPageable(), page.getTotalElements()) : page;
        }
        if (body instanceof List<?> list) {
            List<Object> masked = new ArrayList<>();
            boolean changed = false;
            for (Object item : list) {
                Object maskedItem = maskCopy(item, roles, depth + 1);
                changed |= maskedItem != item;
                masked.add(maskedItem);
            }
            return changed ? masked : list;
        }
        if (body instanceof Map<?, ?> map) {
            Map<Object, Object> masked = new LinkedHashMap<>();
            boolean changed = false;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object maskedValue = maskCopy(entry.getValue(), roles, depth + 1);
                changed |= maskedValue != entry.getValue();
                masked.put(entry.getKey(), maskedValue);
            }
            return changed ? masked : map;
        }
        if (body.getClass().isRecord()) {
            return maskRecord(body, roles, depth);
        }
        if (body instanceof Iterable<?> iterable) {
            iterable.forEach(item -> maskFields(item, roles));
            return body;
        }
        maskFields(body, roles);
        return body;
    }

    private Object maskRecord(Object body, Set<String> roles, int depth) {
        Class<?> type = body.getClass();
        RecordComponent[] components = type.getRecordComponents();
        Object[] values = new Object[components.length];
        Class<?>[] types = new Class<?>[components.length];
        boolean changed = false;
        for (int i = 0; i < components.length; i++) {
            Object value;
            try {
                Method accessor = components[i].getAccessor();
                accessor.setAccessible(true);
                value = accessor.invoke(body);
            } catch (ReflectiveOperationException e) {
                return body;
            }
            Object masked = value;
            if (value instanceof String text) {
                Sensitive annotation = sensitiveOf(type, components[i].getName());
                if (annotation != null && !isPlain(annotation, roles)) {
                    masked = maskValue(text, annotation.type());
                }
            } else if (value != null) {
                masked = maskCopy(value, roles, depth + 1);
            }
            changed |= masked != value;
            values[i] = masked;
            types[i] = components[i].getType();
        }
        if (!changed) {
            return body;
        }
        try {
            Constructor<?> constructor = type.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("민감 정보를 가리지 못했습니다.", e);
        }
    }

    private Sensitive sensitiveOf(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name).getAnnotation(Sensitive.class);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    private boolean isPlain(Sensitive annotation, Set<String> roles) {
        for (String plainRole : annotation.plainRoles()) {
            if (roles.contains(plainRole)) {
                return true;
            }
        }
        return false;
    }

    private void maskFields(Object obj, Set<String> roles) {
        if (obj == null) {
            return;
        }
        for (Field field : obj.getClass().getDeclaredFields()) {
            Sensitive annotation = field.getAnnotation(Sensitive.class);
            if (annotation == null || isPlain(annotation, roles)) {
                continue;
            }
            try {
                field.setAccessible(true);
                Object value = field.get(obj);
                if (value instanceof String text) {
                    field.set(obj, maskValue(text, annotation.type()));
                }
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("민감 정보를 가리지 못했습니다.", e);
            }
        }
    }

    public void maskSensitiveFields(Object obj, boolean applyMasking) {
        if (obj == null || !applyMasking) {
            return;
        }

        Class<?> clazz = obj.getClass();
        Field[] fields = clazz.getDeclaredFields();

        for (Field field : fields) {
            if (field.isAnnotationPresent(Sensitive.class)) {
                try {
                    field.setAccessible(true);
                    Object value = field.get(obj);
                    if (value != null && value instanceof String) {
                        Sensitive annotation = field.getAnnotation(Sensitive.class);
                        String maskedValue = maskValue((String) value, annotation.type());
                        field.set(obj, maskedValue);
                    }
                } catch (IllegalAccessException e) {
                }
            }
        }
    }

    public void maskMapValue(Map<String, Object> map, String key, Sensitive.MaskingType type) {
        if (map == null || !map.containsKey(key)) {
            return;
        }
        Object value = map.get(key);
        if (value instanceof String) {
            map.put(key, maskValue((String) value, type));
        }
    }

    private String maskValue(String value, Sensitive.MaskingType type) {
        if (UnreadableValue.is(value)) {
            return value;
        }
        return switch (type) {
            case RRN -> DataMaskingUtil.maskRRN(value);
            case PHONE -> DataMaskingUtil.maskPhone(value);
            case EMAIL -> DataMaskingUtil.maskEmail(value);
            case ACCOUNT -> DataMaskingUtil.maskAccount(value);
            case NAME -> DataMaskingUtil.maskName(value);
            case ADDRESS -> DataMaskingUtil.maskAddress(value);
            default -> DataMaskingUtil.maskDefault(value);
        };
    }
}
