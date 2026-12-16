package com.lexflow.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import com.lexflow.api.correo.EmisorCorreo;
import com.lexflow.api.security.LimitadorIntentos;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A-4 y M-5: el registro valida el correo y la contraseña, limita los intentos y la prueba
 * gratis espera a que el correo esté confirmado.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:arranque.properties", properties = {
        "spring.datasource.url=jdbc:h2:mem:registro;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "fuero.seguridad.intentos-registro-ip=4",
        "fuero.seguridad.intentos-login=3"
})
class RegistroSeguroHttpTest {
    @LocalServerPort int port;
    @MockitoSpyBean EmisorCorreo emisor;
    @Autowired LimitadorIntentos limitador;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

    // Cada prueba arranca con el contador de su propia IP a cero.
    @BeforeEach
    void limpiarIntentos() {
        for (String ambito : new String[]{"registro-ip", "login-ip", "verificacion-ip"}) {
            limitador.olvidar(ambito, "127.0.0.1");
        }
    }

    @AfterEach
    void cerrarCliente() {
        client.close();
    }

    @Test
    void elRegistroRechazaCorreosInventadosYContrasenasCortas() throws Exception {
        for (String malo : new String[]{"sin-arroba", "dos@@example.test", "sin punto@dominio",
                "@example.test", "espacio en@example.test"}) {
            assertEquals("El correo no tiene un formato válido.",
                    registrar(malo, "prueba-local", 400).get("mensaje").asString());
        }
        assertTrue(registrar(nuevo(), "corta", 400).get("mensaje").asString().contains("al menos"));
        assertEquals("Esa contraseña es demasiado común. Elige otra.",
                registrar(nuevo(), "contrasena", 400).get("mensaje").asString());
        // Ninguno de los rechazos gasta cupo de registros: siguen cabiendo los válidos.
        assertNotNull(registrar(nuevo(), "prueba-local", 200).get("token").asString());
    }

    @Test
    void elRegistroYElLoginCortanLosIntentosEnRafaga() throws Exception {
        String correo = nuevo();
        registrar(correo, "prueba-local", 200);
        for (int i = 0; i < 3; i++) registrar(nuevo(), "prueba-local", 200);
        // Quinto intento desde la misma IP con el límite en cuatro.
        registrar(nuevo(), "prueba-local", 429);

        for (int i = 0; i < 3; i++) enviar("POST", "auth/login", """
                {"email":"%s","password":"equivocada"}
                """.formatted(correo), 400);
        enviar("POST", "auth/login", """
                {"email":"%s","password":"prueba-local"}
                """.formatted(correo), 429);
    }

    @Test
    void laPruebaGratisEsperaALaConfirmacionDelCorreo() throws Exception {
        String correo = nuevo();
        var alta = registrar(correo, "prueba-local", 200);
        assertFalse(alta.get("correoVerificado").asBoolean());
        token = alta.get("token").asString();
        assertFalse(consultar("suscripcion").get("pruebaDisponible").asBoolean());

        String enlace = CorreosDePrueba.token(emisor, correo);
        token = null;
        enviar("POST", "auth/verificar", "{\"token\":\"no-es-un-enlace\"}", 400);
        assertEquals("Correo confirmado.",
                enviar("POST", "auth/verificar", "{\"token\":\"%s\"}".formatted(enlace), 200)
                        .get("mensaje").asString());
        // El enlace es de un solo uso.
        enviar("POST", "auth/verificar", "{\"token\":\"%s\"}".formatted(enlace), 400);

        token = alta.get("token").asString();
        assertTrue(consultar("suscripcion").get("pruebaDisponible").asBoolean());
        token = null;
        assertTrue(enviar("POST", "auth/login", """
                {"email":"%s","password":"prueba-local"}
                """.formatted(correo), 200).get("correoVerificado").asBoolean());
    }

    @Test
    void elReenvioNoDelataQueCorreosExisten() throws Exception {
        String correo = nuevo();
        registrar(correo, "prueba-local", 200);
        enviar("POST", "auth/verificacion", "{\"email\":\"%s\"}".formatted(correo), 204);
        enviar("POST", "auth/verificacion", "{\"email\":\"nadie-" + UUID.randomUUID() + "@example.test\"}", 204);
        // El enlace reenviado sí confirma la cuenta que existe.
        enviar("POST", "auth/verificar",
                "{\"token\":\"%s\"}".formatted(CorreosDePrueba.token(emisor, correo)), 200);
    }

    private String nuevo() {
        return "registro-" + UUID.randomUUID() + "@example.test";
    }

    private JsonNode registrar(String correo, String password, int esperado) throws Exception {
        token = null;
        return enviar("POST", "auth/registro", """
                {"nombreDespacho":"Despacho de prueba","nombreAbogado":"Ana",
                 "email":"%s","password":"%s"}
                """.formatted(correo, password), esperado);
    }

    private JsonNode enviar(String metodo, String ruta, String contenido, int esperado) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + ruta))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .method(metodo, HttpRequest.BodyPublishers.ofString(contenido));
        if (token != null) request.header("Authorization", "Bearer " + token);
        var respuesta = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(esperado, respuesta.statusCode(), metodo + " " + ruta + " -> " + respuesta.body());
        return respuesta.body().isBlank() ? json.createObjectNode() : json.readTree(respuesta.body());
    }

    private JsonNode consultar(String ruta) throws Exception {
        return enviar("GET", ruta, "", 200);
    }
}
