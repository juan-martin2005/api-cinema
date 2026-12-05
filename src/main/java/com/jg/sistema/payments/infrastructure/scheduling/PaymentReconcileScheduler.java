package com.jg.sistema.payments.infrastructure.scheduling;

import com.jg.sistema.payments.application.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PaymentReconcileScheduler {
    private final PaymentService paymentService;
    @Value("${app.jobs-enabled:true}")
    private boolean jobsEnabled;

    @Scheduled(fixedDelayString = "${app.payment-reconcile-delay:30000}")
    public void reconcilePending() {
        if (!jobsEnabled) return;
        paymentService.reconcilePending();
    }
}
