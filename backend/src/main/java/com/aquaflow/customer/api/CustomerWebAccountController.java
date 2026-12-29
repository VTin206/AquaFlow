package com.aquaflow.customer.api;

import com.aquaflow.customer.application.CustomerWebAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Nằm dưới /api/v1/admin nên chỉ ADMIN gọi được (SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin/customers/{id}/account")
@Tag(name = "Customer accounts")
@SecurityRequirement(name = "bearerAuth")
public class CustomerWebAccountController {

    private final CustomerWebAccountService service;

    public CustomerWebAccountController(CustomerWebAccountService service) {
        this.service = service;
    }

    @PostMapping("/lock")
    @Operation(summary = "Lock a customer's web account",
            description = "Idempotent. Ends every session. 409 when the customer has no web account.")
    public ResponseEntity<Void> lock(@PathVariable Long id) {
        service.lockAccount(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/unlock")
    @Operation(summary = "Unlock a customer's web account",
            description = "Idempotent. The customer signs in again with the existing password or Google account.")
    public ResponseEntity<Void> unlock(@PathVariable Long id) {
        service.unlockAccount(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    @Operation(summary = "Permanently delete a customer's web account and profile",
            description = "Cannot be undone. 409 when the customer has no web account, or has any order (cancelled included), "
                    + "bottle, deposit or message-order record.")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        service.deleteAccount(id);
        return ResponseEntity.noContent().build();
    }
}
