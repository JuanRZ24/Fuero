package com.lexflow.api;

import java.util.List;
import java.util.regex.Pattern;

import org.mockito.ArgumentCaptor;

import com.lexflow.api.correo.EmisorCorreo;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

/** Lee el enlace de confirmación que la aplicación «envió», para confirmar correos en las pruebas. */
public final class CorreosDePrueba {

    private static final Pattern TOKEN = Pattern.compile("token=([A-Za-z0-9_-]+)");

    private CorreosDePrueba() {}

    /** El token del último correo enviado a esa dirección. */
    public static String token(EmisorCorreo emisor, String correo) {
        ArgumentCaptor<String> cuerpos = ArgumentCaptor.forClass(String.class);
        verify(emisor, atLeastOnce()).enviar(eq(correo), any(), cuerpos.capture());
        List<String> enviados = cuerpos.getAllValues();
        assertFalse(enviados.isEmpty(), "no se envió ningún correo a " + correo);
        var encontrado = TOKEN.matcher(enviados.get(enviados.size() - 1));
        assertTrue(encontrado.find(), "el correo no trae enlace de confirmación");
        return encontrado.group(1);
    }
}
