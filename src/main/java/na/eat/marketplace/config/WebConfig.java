package na.eat.marketplace.config;

import org.springframework.beans.factory.annotation.Value;
import na.eat.marketplace.web.PasswordChangeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final Path uploadDir;
    private final PasswordChangeInterceptor passwordChange;

    public WebConfig(@Value("${eatna.upload-dir:uploads}") String uploadDir, PasswordChangeInterceptor passwordChange) {
        this.uploadDir = Path.of(uploadDir).toAbsolutePath().normalize();
        this.passwordChange = passwordChange;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(passwordChange)
                .excludePathPatterns("/account/password", "/logout", "/error", "/css/**", "/js/**", "/img/**", "/uploads/**");
    }

    /** Food photos are stored on disk for now; swap for object storage in production (SRS 9). */
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/uploads/**")
                .addResourceLocations(uploadDir.toUri().toString());
    }
}
