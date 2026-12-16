package com.lexflow.api.billing;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "suscripciones")
class Subscription {
    @Id Long despachoId;
    @Column(unique = true) String clienteStripe;
    String suscripcionStripe;
    String estado = "sin_suscripcion";
    String plan = "GRATIS";
    int extras;
    Instant finPeriodo;
    boolean cancelaAlFinal;
    boolean pruebaUsada;
    String correoFirma;
    Integer usuariosFirma;
    @Column(length = 1500) String mensajeFirma;
    Instant fechaSolicitud;

    protected Subscription() {}
    Subscription(Long id) { this.despachoId = id; }

    String vigente() {
        if (("active".equals(estado) || "trialing".equals(estado)) &&
                finPeriodo != null && finPeriodo.isAfter(Instant.now())) return plan;
        return "GRATIS";
    }

    int limite() {
        return switch (vigente()) {
            case "DESPACHO" -> 5 + extras;
            case "FIRMA" -> Math.max(15, 5 + extras);
            default -> 1;
        };
    }
}
