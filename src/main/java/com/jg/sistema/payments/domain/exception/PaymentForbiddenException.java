package com.jg.sistema.payments.domain.exception;

public class PaymentForbiddenException extends RuntimeException {
    public PaymentForbiddenException(String message) {
        super(message);
    }
}
