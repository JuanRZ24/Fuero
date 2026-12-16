package com.lexflow.api.billing;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * Identificadores de evento ya atendidos, con caducidad. La firma se acepta durante 300 s, así
 * que un evento firmado capturado podía reenviarse en bucle dentro de esa ventana y cada copia
 * disparaba una consulta a Stripe más una transacción con bloqueo sobre la fila del despacho.
 * El efecto nunca fue incorrecto (el manejador relee el estado), pero sí amplificaba la carga.
 */
@Component
class EventosProcesados {
    /** Holgada frente a la tolerancia de firma de Stripe, que es de 300 s. */
    private static final Duration VIDA = Duration.ofMinutes(15);
    private static final int TOPE = 50_000;

    private final Map<String, Instant> vistos = new ConcurrentHashMap<>();

    /** Falso si este identificador ya se atendió hace poco. Un evento sin identificador se atiende. */
    boolean esNuevo(String id) {
        if (id == null || id.isBlank()) return true;
        Instant ahora = Instant.now();
        if (vistos.size() > TOPE) vistos.clear();
        vistos.entrySet().removeIf(e -> e.getValue().plus(VIDA).isBefore(ahora));
        return vistos.putIfAbsent(id, ahora) == null;
    }
}
