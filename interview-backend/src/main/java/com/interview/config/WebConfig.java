package com.interview.config;

import com.interview.common.AuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    /** servlet context 相对路径；server.servlet.context-path 未设置，即以 /api/v1 为前缀 */
    public static final String API_PREFIX = "/api/v1";

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authInterceptor)
                .addPathPatterns(API_PREFIX + "/**")
                .excludePathPatterns(
                        API_PREFIX + "/auth/register",
                        API_PREFIX + "/auth/login"
                );
    }
}
