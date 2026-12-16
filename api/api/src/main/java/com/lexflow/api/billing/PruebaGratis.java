package com.lexflow.api.billing;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;

/**
 * Prueba gratis ya reservada. La tabla no pertenece a ningún despacho: así la prueba de 30 días
 * no se repite registrando despachos nuevos con el mismo correo.
 */
@Entity
@Table(name = "pruebas_gratis", indexes = @Index(name = "idx_pruebas_gratis_correo", columnList = "correo"))
class PruebaGratis {
    private static final Set<String> SIN_PUNTOS = Set.of("gmail.com", "googlemail.com");

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false) String correo;
    @Column(nullable = false, unique = true) Long despachoId;
    String clienteStripe;
    @Column(nullable = false) Instant fecha = Instant.now();

    protected PruebaGratis() {}

    PruebaGratis(String correo, Long despachoId, String clienteStripe) {
        this.correo = correo;
        this.despachoId = despachoId;
        this.clienteStripe = clienteStripe;
    }

    /** Minúsculas, sin etiqueta «+» y sin puntos en los dominios que los ignoran. */
    static String normalizar(String correo) {
        if (correo == null) return "";
        String limpio = correo.strip().toLowerCase(Locale.ROOT);
        int arroba = limpio.lastIndexOf('@');
        if (arroba <= 0 || arroba == limpio.length() - 1) return limpio;
        String cuenta = limpio.substring(0, arroba);
        String dominio = limpio.substring(arroba + 1);
        int etiqueta = cuenta.indexOf('+');
        if (etiqueta >= 0) cuenta = cuenta.substring(0, etiqueta);
        if (SIN_PUNTOS.contains(dominio)) cuenta = cuenta.replace(".", "");
        return cuenta.isBlank() ? limpio : cuenta + "@" + dominio;
    }
}
