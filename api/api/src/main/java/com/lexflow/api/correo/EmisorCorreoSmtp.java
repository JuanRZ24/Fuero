package com.lexflow.api.correo;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

/**
 * Entrega por SMTP con las propiedades spring.mail.* de Spring Boot.
 * Se activa con fuero.correo.emisor=smtp.
 */
@Component
@ConditionalOnProperty(name = "fuero.correo.emisor", havingValue = "smtp")
@RequiredArgsConstructor
public class EmisorCorreoSmtp implements EmisorCorreo {

    private final JavaMailSender correo;
    private final CorreoConfig config;

    @Override
    public void enviar(String destino, String asunto, String cuerpo) {
        var mensaje = new SimpleMailMessage();
        if (!config.getRemitente().isBlank()) mensaje.setFrom(config.getRemitente());
        mensaje.setTo(destino);
        mensaje.setSubject(asunto);
        mensaje.setText(cuerpo);
        correo.send(mensaje);
    }

    @Override
    public boolean entrega() {
        return true;
    }
}
