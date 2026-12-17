package com.lexflow.api.correo;

/**
 * Salida de correo intercambiable. La implementación activa la decide
 * {@code fuero.correo.emisor}; cambiar de proveedor no toca el resto de la aplicación.
 */
public interface EmisorCorreo {

    void enviar(String destino, String asunto, String cuerpo);

    /** Falso cuando el correo no sale de la máquina, para no prometer lo que no se entrega. */
    boolean entrega();
}
