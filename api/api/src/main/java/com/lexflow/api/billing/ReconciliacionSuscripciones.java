package com.lexflow.api.billing;

import java.time.Instant;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Vuelve a consultar en Stripe los despachos cuyo estado local dice que pagan pero cuyo periodo
 * ya venció. Sin esto, perder un «invoice.paid» de la renovación deja a un cliente que paga con
 * los límites del plan Gratis hasta que alguien abre el resumen, que es lo que resincroniza hoy.
 */
@Slf4j
@Component
@RequiredArgsConstructor
class ReconciliacionSuscripciones {

    private final BillingConfig config;
    private final BillingService billing;
    private final SubscriptionRepository subscriptions;

    /** Por defecto, al minuto 17 de cada hora. Se ajusta con fuero.billing.reconciliacion. */
    @Scheduled(cron = "${fuero.billing.reconciliacion:0 17 * * * *}")
    void revisarPeriodosVencidos() {
        if (!config.ready()) return;
        for (String cliente : subscriptions.clientesConPeriodoVencido(Instant.now())) {
            try {
                billing.webhook(cliente);
            } catch (Exception e) {
                // Un cliente que falla no debe impedir revisar los demás.
                log.warn("No se pudo reconciliar una suscripción con Stripe: {}", e.getMessage());
            }
        }
    }
}
