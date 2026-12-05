package com.jg.sistema.auth.application.port.out;

public interface TokenGeneratorPort {
    String generateToken(String subject);
    boolean validateToken(String token);
    String extractSubject(String token);

}
