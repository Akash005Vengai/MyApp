package com.lifeos.identity.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ModulePublisher {
    private final String ownerEmail;

    public ModulePublisher(@Value("${LIFEOS_MODULE_PUBLISHER_EMAIL:}") String ownerEmail) {
        this.ownerEmail = ownerEmail.isBlank() ? "" : Accounts.normalizedEmail(ownerEmail);
    }

    // The caller must also verify the account's global module.publish grant.
    public boolean allows(SessionIdentity identity) {
        return ownerEmail.isEmpty() || ownerEmail.equals(identity.getUsername());
    }
}
