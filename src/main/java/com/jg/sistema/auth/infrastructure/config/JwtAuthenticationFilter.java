package com.jg.sistema.auth.infrastructure.config;

import com.jg.sistema.auth.infrastructure.security.JwtService;
import com.jg.sistema.user.application.port.out.UserRepositoryPort;
import com.jg.sistema.user.domain.exception.UserNotFoundException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserDetailsService userDetailsService;
    private final UserRepositoryPort users;


    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");

        if (header != null && header.startsWith("Bearer ")
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = header.substring(7);
            jwtService.parseAndValidate(token).ifPresent(claims -> {
                String userEmail = claims.getSubject();
                if (userEmail == null) {
                    return;
                }
                try {
                    UserDetails userDetails = userDetailsService.loadUserByUsername(userEmail);
                    Number version = claims.get("sessionVersion", Number.class);
                    if (userDetails.isEnabled() && userDetails.isAccountNonLocked() && version != null
                            && version.longValue() == users.sessionVersion(userEmail)) {
                        Authentication authentication = new UsernamePasswordAuthenticationToken(
                                userDetails, null, userDetails.getAuthorities());
                        SecurityContextHolder.getContext().setAuthentication(authentication);
                    }
                } catch (AuthenticationException | UserNotFoundException ex) {
                    SecurityContextHolder.clearContext();
                }
            });
        }

        filterChain.doFilter(request, response);
    }
}
