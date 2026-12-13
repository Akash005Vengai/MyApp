package com.lifeos.system;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class StatusController {

    @GetMapping("/api/v1/status")
    ResponseEntity<ServiceStatus> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new ServiceStatus("available"));
    }

    record ServiceStatus(String status) {}
}
