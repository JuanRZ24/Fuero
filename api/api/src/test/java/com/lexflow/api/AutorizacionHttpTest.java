package com.lexflow.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** C-1 y M-3: nadie se asciende a ADMINISTRADOR y las reglas de rol sí se aplican. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:arranque.properties", properties = {
        "spring.datasource.url=jdbc:h2:mem:autorizacion;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        // Fijo, para poder firmar aquí tokens caducados: ${random.uuid} cambia en cada lectura.
        "jwt.secret=secreto-fijo-de-la-prueba-de-autorizacion"
})
class AutorizacionHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Value("${jwt.secret}") String secreto;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;
    private String tokenAdmin;
    private String correoAdmin;
    private String correoProyectista;
    private long idProyectista;
    private long idAdmin;

    @BeforeEach
    void prepararDespacho() throws Exception {
        token = null;
        String sufijo = UUID.randomUUID().toString();
        correoAdmin = "admin-" + sufijo + "@example.test";
        correoProyectista = "dani-" + sufijo + "@example.test";
        tokenAdmin = enviar("POST", "auth/registro", """
                {"nombreDespacho":"Despacho de roles","nombreAbogado":"Ana",
                 "email":"%s","password":"prueba-local"}
                """.formatted(correoAdmin), 200).get("token").asString();
        token = tokenAdmin;
        idAdmin = consultar("usuarios").get(0).get("id").asLong();
        idProyectista = enviar("POST", "usuarios", """
                {"nombre":"Dani","email":"%s","rol":"PROYECTISTA",
                 "passwordHash":"prueba-local"}
                """.formatted(correoProyectista), 201).get("id").asLong();
    }

    @AfterEach
    void cerrarCliente() {
        client.close();
    }

    @Test
    void unProyectistaNoSeAsciendeNiLlegaALaFacturacion() throws Exception {
        token = ingresar(correoProyectista);
        enviar("GET", "suscripcion", "", 403);
        enviar("PUT", "usuarios/" + idProyectista, "{\"rol\":\"ADMINISTRADOR\"}", 403);
        enviar("POST", "usuarios", """
                {"nombre":"Colado","email":"colado-%s@example.test","rol":"ADMINISTRADOR",
                 "passwordHash":"prueba-local"}
                """.formatted(UUID.randomUUID()), 403);
        enviar("DELETE", "usuarios/" + idAdmin, "", 403);
        // El rol no cambió, así que la facturación le sigue cerrada con el mismo token.
        enviar("GET", "suscripcion", "", 403);
        token = tokenAdmin;
        assertEquals("PROYECTISTA", consultar("usuarios/" + idProyectista).get("rol").asString());
    }

    @Test
    void elAdministradorNoCambiaSuPropioRolNiSeDaDeBaja() throws Exception {
        enviar("PUT", "usuarios/" + idAdmin, "{\"rol\":\"PROYECTISTA\"}", 409);
        enviar("PUT", "usuarios/" + idAdmin, "{\"activo\":false}", 409);
        enviar("DELETE", "usuarios/" + idAdmin, "", 409);
        assertEquals("ADMINISTRADOR", consultar("usuarios/" + idAdmin).get("rol").asString());
        // Sobre otro usuario sí puede, incluido ascenderlo.
        enviar("PUT", "usuarios/" + idProyectista, "{\"rol\":\"COORDINADOR\"}", 200);
        assertEquals("COORDINADOR", consultar("usuarios/" + idProyectista).get("rol").asString());
    }

    @Test
    void lasReglasDeRolEnPlantillasYaSeAplican() throws Exception {
        // El administrador conserva el acceso que tenía.
        enviar("POST", "plantillas", "{\"nombre\":\"Carátula\"}", 200);
        assertEquals(1, consultar("plantillas").size());
        token = ingresar(correoProyectista);
        // @EnableMethodSecurity activo: un proyectista lee pero no crea.
        assertEquals(1, consultar("plantillas").size());
        enviar("POST", "plantillas", "{\"nombre\":\"Prohibida\"}", 403);
    }

    /** A-3: desactivar a alguien tiene que cerrarle la puerta, o el cupo de asientos no vale. */
    @Test
    void unUsuarioDesactivadoNoEntraNiConservaSuToken() throws Exception {
        String tokenDani = ingresar(correoProyectista);
        token = tokenDani;
        assertEquals(2, consultar("usuarios").size());

        token = tokenAdmin;
        enviar("PUT", "usuarios/" + idProyectista, "{\"activo\":false}", 200);
        assertEquals(1, consultar("suscripcion").get("usuarios").asInt(), "deja de ocupar asiento");

        // El token que ya tenía deja de servir y tampoco puede volver a entrar.
        token = tokenDani;
        enviar("GET", "usuarios", "", 401);
        token = null;
        enviar("POST", "auth/login", """
                {"email":"%s","password":"prueba-local"}
                """.formatted(correoProyectista), 400);

        // Al reactivarlo vuelve a entrar con normalidad.
        token = tokenAdmin;
        enviar("PUT", "usuarios/" + idProyectista, "{\"activo\":true}", 200);
        token = ingresar(correoProyectista);
        assertEquals(2, consultar("usuarios").size());
    }

    /** A-1: la entidad Usuario se serializa tal cual, así que no debe llevar secretos. */
    @Test
    void elUsuarioNoViajaConHashNiTokenDeGoogle() throws Exception {
        jdbc.update("UPDATE usuarios SET google_refresh_token = ? WHERE email = ?",
                "1//04-token-de-drive", correoProyectista);
        for (JsonNode usuario : consultar("usuarios")) {
            for (String secreto : new String[]{"passwordHash", "password", "googleRefreshToken", "authorities"}) {
                assertFalse(usuario.has(secreto), secreto + " sigue en la respuesta: " + usuario);
            }
            assertTrue(usuario.has("email"));
            assertTrue(usuario.has("rol"));
            assertTrue(usuario.has("activo"));
        }
        var detalle = consultar("usuarios/" + idProyectista);
        assertFalse(detalle.has("passwordHash"), detalle.toString());
        assertFalse(detalle.has("googleRefreshToken"), detalle.toString());
        assertFalse(consultar("usuarios/rol/PROYECTISTA").get(0).has("password"));
        // El alta sigue aceptando passwordHash: el frontend no cambia.
        assertEquals("Dani", detalle.get("nombre").asString());
    }

    /** B-5: el filtro atrapaba excepciones de una librería que no se usa, así que el motivo se perdía. */
    @Test
    void losTokensInvalidosDicenSuMotivo() throws Exception {
        token = "esto.no.es.un.token";
        assertEquals("El token de acceso es inválido.",
                enviar("GET", "usuarios", "", 401).get("error").asString());

        token = com.auth0.jwt.JWT.create().withSubject(correoAdmin)
                .withExpiresAt(new java.util.Date(System.currentTimeMillis() - 60_000))
                .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256(secreto));
        assertEquals("El token de acceso ha expirado.",
                enviar("GET", "usuarios", "", 401).get("error").asString());

        token = com.auth0.jwt.JWT.create().withSubject(correoAdmin)
                .withExpiresAt(new java.util.Date(System.currentTimeMillis() + 60_000))
                .sign(com.auth0.jwt.algorithms.Algorithm.HMAC256("otro-secreto-distinto"));
        assertEquals("El token de acceso es inválido.",
                enviar("GET", "usuarios", "", 401).get("error").asString());
    }

    private String ingresar(String correo) throws Exception {
        token = null;
        return enviar("POST", "auth/login", """
                {"email":"%s","password":"prueba-local"}
                """.formatted(correo), 200).get("token").asString();
    }

    private JsonNode enviar(String metodo, String ruta, String contenido, int esperado) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + ruta))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .method(metodo, HttpRequest.BodyPublishers.ofString(contenido));
        if (token != null) request.header("Authorization", "Bearer " + token);
        var respuesta = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(esperado, respuesta.statusCode(), metodo + " " + ruta + " -> " + respuesta.body());
        if (respuesta.body().isBlank()) return json.createObjectNode();
        try {
            return json.readTree(respuesta.body());
        } catch (RuntimeException noEsJson) {
            return json.createObjectNode();
        }
    }

    private JsonNode consultar(String ruta) throws Exception {
        return enviar("GET", ruta, "", 200);
    }
}
