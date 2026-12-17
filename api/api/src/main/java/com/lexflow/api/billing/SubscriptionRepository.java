package com.lexflow.api.billing;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SubscriptionRepository extends JpaRepository<Subscription, Long> {
    Optional<Subscription> findByClienteStripe(String cliente);

    /**
     * Despachos cuyo estado local dice que pagan pero cuyo periodo ya venció: si se perdió un
     * «invoice.paid» de la renovación, el cliente queda con los límites de Gratis hasta que
     * alguien abra el resumen. Son los que hay que volver a consultar en Stripe.
     */
    @Query("select s.clienteStripe from Subscription s where s.clienteStripe is not null "
            + "and s.suscripcionStripe is not null and s.estado in ('active', 'trialing') "
            + "and (s.finPeriodo is null or s.finPeriodo < :ahora)")
    List<String> clientesConPeriodoVencido(@Param("ahora") Instant ahora);
}
