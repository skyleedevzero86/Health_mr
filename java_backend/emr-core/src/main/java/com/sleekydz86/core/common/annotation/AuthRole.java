package com.sleekydz86.core.common.annotation;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface AuthRole {
    String[] value() default {};
    String[] roles() default {};
    String[] permissions() default {};
    String[] anyPermissions() default {};
}
