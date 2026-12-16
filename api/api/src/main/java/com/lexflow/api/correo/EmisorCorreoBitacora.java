package com.lexflow.api.correo;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/**
 * Emisor por defecto para desarrollo: escribe el mensaje en el registro en vez de enviarlo.
 * Sirve para probar el flujo completo sin servidor de correo, nunca para producción.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "fuero.correo.emisor", havingValue = "bitacora", matchIfMissing = true)
public class EmisorCorreoBitacora implements EmisorCorreo {

    @Override
    public void enviar(String destino, String asunto, String cuerpo) {
        log.warn("Correo NO enviado (fuero.correo.emisor=bitacora). Destino: {} · Asunto: {}\n{}",
                destino, asunto, cuerpo);
    }

    @Override
    public boolean entrega() {
        return false;
    }
}
