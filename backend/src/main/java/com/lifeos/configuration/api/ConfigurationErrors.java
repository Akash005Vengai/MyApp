package com.lifeos.configuration.api;

import com.lifeos.configuration.application.ModuleCatalog;
import com.lifeos.configuration.application.InvalidDefinition;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {ModuleAdminController.class, ModuleRecordsController.class, ModuleReleaseController.class, ReleaseBatchController.class, RecordRelationshipsController.class})
class ConfigurationErrors {
    @ExceptionHandler(ModuleCatalog.Unavailable.class)
    ResponseEntity<Void> unavailable() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(ModuleCatalog.Conflict.class)
    ResponseEntity<Void> stale() {
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(InvalidDefinition.class)
    ResponseEntity<ProblemDetail> invalid(InvalidDefinition error) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, error.getMessage()));
    }
}
