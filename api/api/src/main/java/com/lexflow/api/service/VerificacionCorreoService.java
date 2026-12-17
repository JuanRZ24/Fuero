package com.lexflow.api.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lexflow.api.correo.CorreoConfig;
import com.lexflow.api.correo.EmisorCorreo;
import com.lexflow.api.repository.UsuarioRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Confirmación del correo de una cuenta. La prueba gratis de 30 días se apoya por completo en
 * la propiedad del buzón, así que sin esta confirmación bastaba inventar direcciones para
 * estrenar pruebas sin fin.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VerificacionCorreoService {

    private static final SecureRandom ALEATORIO = new SecureRandom();

    private final UsuarioRepository usuarios;
    private final EmisorCorreo emisor;
    private final CorreoConfig config;

    /** Genera un enlace nuevo, guarda su huella y lo manda. No falla el registro si el correo no sale. */
    @Transactional
    public void enviarEnlace(String correo) {
        usuarios.buscarPorCorreo(correo).ifPresent(usuario -> {
            if (Boolean.TRUE.equals(usuario.getCorreoVerificado())) return;
            byte[] bytes = new byte[32];
            ALEATORIO.nextBytes(bytes);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            Instant expira = Instant.now().plus(Duration.ofHours(Math.max(1, config.getHorasValidez())));
            usuarios.guardarHuellaDeVerificacion(usuario.getId(), huella(token), expira);
            try {
                emisor.enviar(usuario.getEmail(), "Confirma tu correo en Fuero", cuerpo(token));
            } catch (RuntimeException e) {
                // El alta ya está hecha; el administrador puede pedir otro envío.
                log.error("No se pudo enviar el correo de confirmación", e);
            }
        });
    }

    /** Confirma la cuenta del enlace. Devuelve falso si el enlace no existe o ya caducó. */
    @Transactional
    public boolean confirmar(String token) {
        if (token == null || token.isBlank()) return false;
        return usuarios.buscarPorHuellaDeVerificacion(huella(token)).map(usuario -> {
            if (usuario.getTokenVerificacionExpira() == null
                    || usuario.getTokenVerificacionExpira().isBefore(Instant.now())) return false;
            usuarios.confirmarCorreo(usuario.getId());
            return true;
        }).orElse(false);
    }

    /** Si el correo de esta cuenta está confirmado. */
    public boolean verificado(String correo) {
        return correo != null && usuarios.contarCorreosVerificados(correo) > 0;
    }

    private String cuerpo(String token) {
        String base = config.getEnlaceBase();
        String enlace = base == null || base.isBlank()
                ? "Usa este código en la pantalla de confirmación: " + token
                : base + "/verificar-correo?token=" + token;
        return """
                Gracias por crear tu despacho en Fuero.

                Confirma tu correo para activar la prueba gratis de 30 días:
                %s

                El enlace caduca en %d horas. Si no fuiste tú, ignora este mensaje.
                """.formatted(enlace, config.getHorasValidez());
    }

    static String huella(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
