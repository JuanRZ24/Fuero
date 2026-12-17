package com.lexflow.api.billing;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Prueba gratis ya reservada. La tabla no pertenece a ningún despacho: así la prueba de 30 días
 * no se repite registrando despachos nuevos con el mismo correo.
 */
@Entity
@Table(name = "pruebas_gratis")
class PruebaGratis {
    /** Dominios que entregan al mismo buzón con otro nombre. */
    private static final Map<String, String> ALIAS = Map.of("googlemail.com", "gmail.com");
    private static final Set<String> SIN_PUNTOS = Set.of("gmail.com");
    /** Proveedores que tratan «+etiqueta» como el mismo buzón. En los demás puede ser otra cuenta. */
    private static final Set<String> CON_ETIQUETA = Set.of("gmail.com", "outlook.com", "hotmail.com",
            "live.com", "msn.com", "yahoo.com", "icloud.com", "me.com", "mac.com", "protonmail.com",
            "proton.me", "pm.me", "fastmail.com", "zoho.com", "gmx.com", "yandex.com");

    // La restricción única es la que de verdad serializa a dos despachos que reservan a la vez:
    // cada uno bloquea su propia fila, así que la comprobación previa no los ordena entre sí.
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) Long id;
    @Column(nullable = false, unique = true) String correo;
    @Column(nullable = false, unique = true) Long despachoId;
    String clienteStripe;
    @Column(nullable = false) Instant fecha = Instant.now();

    protected PruebaGratis() {}

    PruebaGratis(String correo, Long despachoId, String clienteStripe) {
        this.correo = correo;
        this.despachoId = despachoId;
        this.clienteStripe = clienteStripe;
    }

    /**
     * Minúsculas, dominio canónico (googlemail.com es gmail.com), sin etiqueta «+» en los
     * proveedores que la ignoran y sin puntos en los dominios que los ignoran.
     */
    static String normalizar(String correo) {
        if (correo == null) return "";
        String limpio = correo.strip().toLowerCase(Locale.ROOT);
        int arroba = limpio.lastIndexOf('@');
        if (arroba <= 0 || arroba == limpio.length() - 1) return limpio;
        String cuenta = limpio.substring(0, arroba);
        String dominio = ALIAS.getOrDefault(limpio.substring(arroba + 1), limpio.substring(arroba + 1));
        int etiqueta = cuenta.indexOf('+');
        if (etiqueta >= 0 && CON_ETIQUETA.contains(dominio)) cuenta = cuenta.substring(0, etiqueta);
        if (SIN_PUNTOS.contains(dominio)) cuenta = cuenta.replace(".", "");
        return cuenta.isBlank() ? limpio : cuenta + "@" + dominio;
    }
}
