package com.jg.sistema;

import com.jg.sistema.payments.application.PaymentService;
import com.jg.sistema.payments.infrastructure.scheduling.PaymentReconcileScheduler;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class PaymentReconcileSchedulerTests {

    @Test
    void doesNotCallServiceWhenJobsDisabled() {
        PaymentService paymentService = mock(PaymentService.class);
        PaymentReconcileScheduler scheduler = new PaymentReconcileScheduler(paymentService);
        ReflectionTestUtils.setField(scheduler, "jobsEnabled", false);

        scheduler.reconcilePending();

        verifyNoInteractions(paymentService);
    }

    @Test
    void callsServiceWhenJobsEnabled() {
        PaymentService paymentService = mock(PaymentService.class);
        PaymentReconcileScheduler scheduler = new PaymentReconcileScheduler(paymentService);
        ReflectionTestUtils.setField(scheduler, "jobsEnabled", true);

        scheduler.reconcilePending();

        verify(paymentService, times(1)).reconcilePending();
    }
}
