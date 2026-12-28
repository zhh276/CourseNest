package com.coursenest.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class FrontendDevConfig implements WebMvcConfigurer {

    private final String frontendResourceLocation;
    private final String assetsResourceLocation;

    public FrontendDevConfig(
            @Value("${app.frontend-directory:../frontend}") String frontendDirectory
    ) {
        Path directory = resolveFrontendDirectory(frontendDirectory);
        this.frontendResourceLocation = toDirectoryLocation(directory);
        this.assetsResourceLocation = toDirectoryLocation(
                directory.resolve("assets")
        );
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/*.html")
                .addResourceLocations(frontendResourceLocation)
                .setCachePeriod(0);
        registry.addResourceHandler("/assets/**")
                .addResourceLocations(assetsResourceLocation)
                .setCachePeriod(0);
    }

    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        registry.addViewController("/").setViewName("forward:/index.html");
    }

    private static Path resolveFrontendDirectory(String configuredDirectory) {
        Path workingDirectory = Path.of("").toAbsolutePath().normalize();
        List<Path> candidates = List.of(
                Path.of(configuredDirectory).toAbsolutePath().normalize(),
                workingDirectory.resolve("frontend").normalize(),
                workingDirectory.resolve("../frontend").normalize()
        );

        return candidates.stream()
                .filter(Files::isDirectory)
                .filter(path -> Files.isRegularFile(path.resolve("index.html")))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Frontend directory not found. Checked: " + candidates
                ));
    }

    private static String toDirectoryLocation(Path directory) {
        if (!Files.isDirectory(directory)) {
            throw new IllegalStateException(
                    "Static resource directory does not exist: " + directory
            );
        }
        String location = directory.toUri().toString();
        return location.endsWith("/") ? location : location + "/";
    }
}
