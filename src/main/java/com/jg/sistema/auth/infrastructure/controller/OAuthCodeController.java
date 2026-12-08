package com.jg.sistema.auth.infrastructure.controller;
import com.jg.sistema.auth.application.service.OAuthAccountService;
import com.jg.sistema.auth.application.command.TokenPair;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
@RestController @RequestMapping("/api/auth/oauth") @RequiredArgsConstructor
public class OAuthCodeController {
    private final OAuthAccountService accounts;
    public record Code(@NotBlank String code) {}
    @PostMapping("/exchange") public TokenPair exchange(@Valid @RequestBody Code code) { return accounts.exchange(code.code(),false); }
    @Deprecated
    @SecurityRequirement(name = "bearerAuth")
    @Operation(
            deprecated = true,
            summary = "Link OAuth provider code (deprecated)",
            description = "Deprecated: verified provider emails are now auto-linked during OAuth sign-in. Redeems the one-time code only if it belongs to the authenticated user; use POST /api/auth/oauth/exchange instead."
    )
    @PostMapping("/link") @PreAuthorize("isAuthenticated()") public TokenPair link(@Valid @RequestBody Code code) { return accounts.exchange(code.code(),true); }
}
