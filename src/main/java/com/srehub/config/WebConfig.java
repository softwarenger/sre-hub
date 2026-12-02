package com.srehub.config;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

@Configuration
public class WebConfig {

    @Bean
    FilterRegistrationBean<ApiTokenFilter> apiTokenFilter(SreHubProperties properties) {
        if (!StringUtils.hasText(properties.apiToken())) {
            throw new IllegalStateException(
                    "SRE_HUB_API_TOKEN ortam degiskeni tanimlanmali (sre-hub.api-token bos olamaz)");
        }
        FilterRegistrationBean<ApiTokenFilter> registration =
                new FilterRegistrationBean<>(new ApiTokenFilter(properties.apiToken()));
        registration.addUrlPatterns("/api/*");
        return registration;
    }
}
