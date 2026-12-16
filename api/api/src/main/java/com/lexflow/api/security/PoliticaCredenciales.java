package com.lexflow.api.security;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/** Formato de correo y fuerza mínima de contraseña, iguales en el registro y en el alta de usuarios. */
@Component
@RequiredArgsConstructor
public class PoliticaCredenciales {

    // Formato razonable y acotado: una arroba, dominio con punto y sin espacios ni comas.
    private static final Pattern CORREO = Pattern.compile(
            "^[A-Za-z0-9!#$%&'*+/=?^_`{|}~.-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");
    private static final Set<String> COMUNES = Set.of("password", "contrasena", "contraseña", "12345678",
            "123456789", "1234567890", "qwertyuiop", "administrador", "password1", "passw0rd",
            "abogados123", "fuero12345", "iloveyou1", "bienvenido", "despacho123");

    private final SeguridadConfig config;

    public boolean correoValido(String correo) {
        return correo != null && correo.length() <= 254 && CORREO.matcher(correo.strip()).matches();
    }

    /** Null si la contraseña pasa; si no, el motivo para el usuario. */
    public String motivoPasswordInvalida(String password) {
        if (password == null || password.length() < config.getPasswordMinima())
            return "La contraseña debe tener al menos " + config.getPasswordMinima() + " caracteres.";
        if (COMUNES.contains(password.toLowerCase(Locale.ROOT)))
            return "Esa contraseña es demasiado común. Elige otra.";
        return null;
    }
}
