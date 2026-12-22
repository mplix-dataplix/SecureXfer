package com.example.my_drive.config;

import com.example.my_drive.controller.AreaInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class AreaWebConfig implements WebMvcConfigurer {

    private final AreaInterceptor areaInterceptor;

    public AreaWebConfig(AreaInterceptor areaInterceptor) {
        this.areaInterceptor = areaInterceptor;
    }

    /** Every address of the form /{area}/...; the pages that have no area are left out. */
    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(areaInterceptor)
                .addPathPatterns("/*/**")
                .excludePathPatterns("/login", "/logout", "/error", "/dashboard", "/css/**", "/js/**", "/img/**");
    }
}
