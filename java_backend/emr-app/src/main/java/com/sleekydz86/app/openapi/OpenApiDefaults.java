package com.sleekydz86.app.openapi;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;

@Configuration(proxyBeanMethods = false)
@PropertySource(value = "classpath:openapi-defaults.properties", encoding = "UTF-8")
public class OpenApiDefaults {
}
