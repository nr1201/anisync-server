package com.example.anisync_server;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 將 /videos/** 網址映射到剛剛放影片的 videos/ 資料夾
        registry.addResourceHandler("/videos/**")
                .addResourceLocations("file:videos/");
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // 開放前端跨域存取切片
        registry.addMapping("/**")
                .allowedOriginPatterns("*")
                .allowedMethods("GET", "HEAD", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }
}
