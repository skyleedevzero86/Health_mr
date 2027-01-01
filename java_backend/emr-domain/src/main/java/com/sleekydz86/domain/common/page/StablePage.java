package com.sleekydz86.domain.common.page;

import com.sleekydz86.core.common.exception.custom.ValidationException;
import jakarta.persistence.Transient;
import org.springframework.data.core.PropertyPath;
import org.springframework.data.core.PropertyReferenceException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.util.ReflectionUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

public final class StablePage {

    private StablePage() {
    }

    public static Pageable of(Pageable requested, Class<?> entity, String idProperty) {
        if (requested.isUnpaged()) {
            return requested;
        }
        List<Sort.Order> orders = new ArrayList<>();
        Sort.Direction direction = Sort.Direction.ASC;
        for (Sort.Order order : requested.getSort()) {
            orders.add(order.withProperty(sortable(entity, order.getProperty(), idProperty)));
            direction = order.getDirection();
        }
        Sort sort = Sort.by(orders);
        if (sort.getOrderFor(idProperty) != null) {
            return requested.getSort().equals(sort) ? requested : PageRequest.of(requested.getPageNumber(), requested.getPageSize(), sort);
        }
        return PageRequest.of(requested.getPageNumber(), requested.getPageSize(), sort.and(Sort.by(direction, idProperty)));
    }

    private static String sortable(Class<?> entity, String property, String idProperty) {
        if (property.equals("id") && ReflectionUtils.findField(entity, "id") == null) {
            return idProperty;
        }
        try {
            PropertyPath whole = PropertyPath.from(property, entity);
            for (PropertyPath path : whole) {
                if (path.isCollection() || !stored(path)) {
                    throw new ValidationException("정렬 기준이 올바르지 않습니다.");
                }
            }
            return whole.toDotPath();
        } catch (PropertyReferenceException | IllegalArgumentException exception) {
            throw new ValidationException("정렬 기준이 올바르지 않습니다.", exception);
        }
    }

    private static boolean stored(PropertyPath path) {
        Field field = ReflectionUtils.findField(path.getOwningType().getType(), path.getSegment());
        return field != null && !Modifier.isStatic(field.getModifiers()) && !Modifier.isTransient(field.getModifiers())
                && !field.isAnnotationPresent(Transient.class);
    }
}
