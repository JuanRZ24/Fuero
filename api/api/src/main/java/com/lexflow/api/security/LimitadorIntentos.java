package com.lexflow.api.security;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Cuenta intentos por clave (IP o correo) en una ventana deslizante, en memoria y sin
 * dependencias. Basta para frenar la fuerza bruta y el alta masiva de despachos en un
 * solo nodo; con varias instancias detrás de un balanceador el límite es por instancia.
 */
@Component
public class LimitadorIntentos {

    private record Ventana(Instant inicio, AtomicInteger cuenta) {}

    private final Map<String, Ventana> ventanas = new ConcurrentHashMap<>();
    private final SeguridadConfig config;

    public LimitadorIntentos(SeguridadConfig config) {
        this.config = config;
    }

    /** Suma un intento y responde 429 al pasarse del límite. */
    public void exigirCupo(String ambito, String clave, int limite) {
        if (clave == null || clave.isBlank() || limite <= 0) return;
        Duration ventana = Duration.ofMinutes(Math.max(1, config.getVentanaMinutos()));
        Instant ahora = Instant.now();
        limpiar(ahora, ventana);
        var actual = ventanas.compute(ambito + "|" + clave, (k, previa) ->
                previa == null || previa.inicio().plus(ventana).isBefore(ahora)
                        ? new Ventana(ahora, new AtomicInteger(1))
                        : new Ventana(previa.inicio(), sumar(previa.cuenta())));
        if (actual.cuenta().get() > limite)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Demasiados intentos. Espera unos minutos y vuelve a probar.");
    }

    /** Un intento que salió bien no cuenta en contra. */
    public void olvidar(String ambito, String clave) {
        if (clave != null) ventanas.remove(ambito + "|" + clave);
    }

    private static AtomicInteger sumar(AtomicInteger cuenta) {
        cuenta.incrementAndGet();
        return cuenta;
    }

    /** Evita que el mapa crezca sin fin cuando cambian las claves todo el tiempo. */
    private void limpiar(Instant ahora, Duration ventana) {
        if (ventanas.size() < 10_000) return;
        ventanas.entrySet().removeIf(e -> e.getValue().inicio().plus(ventana).isBefore(ahora));
    }
}
