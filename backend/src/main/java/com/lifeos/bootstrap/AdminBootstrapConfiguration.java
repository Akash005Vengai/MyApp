package com.lifeos.bootstrap;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.lifeos.identity.application.AdminBootstrap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class AdminBootstrapConfiguration {
    @Bean
    ApplicationRunner adminBootstrapRunner(
            AdminBootstrap bootstrap,
            @Value("${LIFEOS_BOOTSTRAP_EMAIL:}") String email,
            @Value("${LIFEOS_BOOTSTRAP_PASSWORD_FILE:}") String passwordFile) {
        return arguments -> {
            if (email.isBlank() && passwordFile.isBlank()) {
                return;
            }
            if (email.isBlank() || passwordFile.isBlank()) {
                throw new IllegalStateException("Admin bootstrap requires an email and a password file");
            }
            Path path = Path.of(passwordFile);
            if (!Files.isRegularFile(path)) {
                throw new IllegalStateException("Admin bootstrap requires a regular password file");
            }
            try (var stream = Files.newInputStream(path)) {
                byte[] bytes = stream.readNBytes(75);
                if (bytes.length == 75) {
                    throw new IllegalStateException("Admin bootstrap password file is too long");
                }
                String password = new String(bytes, StandardCharsets.UTF_8).replaceFirst("\\r?\\n$", "");
                bootstrap.initialize(email, password);
            }
        };
    }
}
