package com.sleekydz86.core.config;

import jakarta.servlet.MultipartConfigElement;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.servlet.MultipartConfigFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

@Configuration
public class UploadLimitConfig {

    @Bean
    public MultipartConfigElement multipartConfigElement(
            @Value("${spring.servlet.multipart.max-file-size:20MB}") DataSize file,
            @Value("${spring.servlet.multipart.max-request-size:21MB}") DataSize request) {
        MultipartConfigFactory factory = new MultipartConfigFactory();
        factory.setMaxFileSize(file);
        factory.setMaxRequestSize(request);
        return factory.createMultipartConfig();
    }
}
