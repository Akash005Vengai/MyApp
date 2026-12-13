package com.lifeos.bootstrap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

@SpringBootApplication(
        scanBasePackages = "com.lifeos",
        exclude = UserDetailsServiceAutoConfiguration.class)
public class LifeOsApplication {

    public static void main(String[] args) {
        if (args.length > 0 && "recover-super-admin".equals(args[0])) {
            SuperAdminRecoveryCommand.run(args);
            return;
        }
        SpringApplication.run(LifeOsApplication.class, args);
    }
}
