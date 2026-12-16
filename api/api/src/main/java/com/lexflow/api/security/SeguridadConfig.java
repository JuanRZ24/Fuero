package com.lexflow.api.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import lombok.Getter;
import lombok.Setter;

/** Política de contraseñas y límite de intentos. Todo configurable, sin dependencias extra. */
@Component
@ConfigurationProperties("fuero.seguridad")
@Getter @Setter
public class SeguridadConfig {
    /** Longitud mínima de la contraseña al registrarse o dar de alta un usuario. */
    private int passwordMinima = 10;
    /** Minutos de la ventana en la que se cuentan los intentos. */
    private int ventanaMinutos = 15;
    /** Registros permitidos por dirección IP dentro de la ventana. */
    private int intentosRegistroIp = 20;
    /** Ingresos fallidos permitidos por IP y por correo dentro de la ventana. */
    private int intentosLogin = 10;
    /** Reenvíos del correo de confirmación permitidos por IP dentro de la ventana. */
    private int intentosVerificacion = 10;
}
