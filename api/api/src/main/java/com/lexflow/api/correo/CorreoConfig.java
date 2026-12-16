package com.lexflow.api.correo;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import lombok.Getter;
import lombok.Setter;

/**
 * Configuración del correo saliente. «emisor» elige la implementación de {@link EmisorCorreo}:
 * «bitacora» (por defecto) solo escribe el enlace en el registro de la aplicación y
 * «smtp» lo envía de verdad con las propiedades spring.mail.*.
 */
@Component
@ConfigurationProperties("fuero.correo")
@Getter @Setter
public class CorreoConfig {
    /** bitacora | smtp */
    private String emisor = "bitacora";
    /** Remitente de los correos salientes. */
    private String remitente = "";
    /** Origen del frontend al que apunta el enlace de confirmación. */
    private String enlaceBase = "";
    /** Horas de validez del enlace de confirmación. */
    private int horasValidez = 48;

    /** Un emisor que de verdad entrega correo está configurado. */
    public boolean entregaDeVerdad() {
        return "smtp".equalsIgnoreCase(emisor) && !remitente.isBlank();
    }
}
