package com.lifeos.bootstrap;

import java.io.Console;
import java.util.Arrays;

import com.lifeos.identity.application.OperatorAdminRecovery;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;

final class SuperAdminRecoveryCommand {
    private SuperAdminRecoveryCommand() {
    }

    static void run(String[] args) {
        if (args.length != 2) {
            throw new IllegalArgumentException("Usage: recover-super-admin <admin-email>");
        }
        Console console = System.console();
        if (console == null) {
            throw new IllegalStateException("Super Admin recovery requires an interactive terminal");
        }
        char[] password = console.readPassword("New Super Admin password: ");
        char[] confirmation = console.readPassword("Confirm new password: ");
        try {
            if (password == null || !Arrays.equals(password, confirmation)) {
                throw new IllegalArgumentException("Password confirmation did not match");
            }
            var application = new SpringApplication(LifeOsApplication.class);
            application.setWebApplicationType(WebApplicationType.NONE);
            try (var context = application.run("--spring.main.web-application-type=none", "--spring.flyway.enabled=false")) {
                context.getBean(OperatorAdminRecovery.class).recover(args[1], new String(password));
            }
            console.writer().println("Super Admin password replaced and sessions revoked.");
        } finally {
            if (password != null) Arrays.fill(password, '\0');
            if (confirmation != null) Arrays.fill(confirmation, '\0');
        }
    }
}
