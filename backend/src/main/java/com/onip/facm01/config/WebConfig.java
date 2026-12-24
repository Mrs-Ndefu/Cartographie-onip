package com.onip.facm01.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final PrincipalSeulInterceptor principalSeul;

    public WebConfig(PrincipalSeulInterceptor principalSeul) {
        this.principalSeul = principalSeul;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(principalSeul).addPathPatterns(PrincipalSeulInterceptor.CHEMINS);
    }
}
