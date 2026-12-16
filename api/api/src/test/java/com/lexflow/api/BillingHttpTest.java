package com.lexflow.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.TestPropertySource;
import com.lexflow.api.correo.EmisorCorreo;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:arranque.properties", properties = {
        "spring.datasource.url=jdbc:h2:mem:billing;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "fuero.billing.enabled=true",
        "fuero.billing.key=sk_test_falso",
        "fuero.billing.webhook=whsec_prueba",
        "fuero.billing.solo=",
        "fuero.billing.despacho=",
        "fuero.billing.extra="
})
class BillingHttpTest {
    @LocalServerPort int port;
    @MockitoSpyBean EmisorCorreo emisor;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;
    private String correo;

    @Test
    void gratisConservaLecturaPeroNoCreaPlantillasNiMovimientos() throws Exception {
        enviar("POST", "plantillas", "{\"nombre\":\"Demo\"}", 402);
        enviar("POST", "movimientos", "{\"asuntoId\":1}", 402);
        assertTrue(consultar("plantillas").isEmpty());
    }

    @BeforeEach
    void registrarDespacho() throws Exception {
        correo = UUID.randomUUID() + "@example.test";
        token = enviar("POST", "auth/registro", """
                {"nombreDespacho":"Despacho de prueba","nombreAbogado":"Ana",
                 "email":"%s","password":"prueba-local"}
                """.formatted(correo), 200).get("token").asString();
    }

    @AfterEach
    void cerrarCliente() {
        client.close();
    }

    private JsonNode enviar(String metodo, String ruta, String contenido, int esperado) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + ruta))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .method(metodo, HttpRequest.BodyPublishers.ofString(contenido));
        if (token != null) request.header("Authorization", "Bearer " + token);
        var respuesta = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(esperado, respuesta.statusCode(), metodo + " " + ruta);
        return respuesta.body().isBlank() || esperado >= 400 ? json.createObjectNode() : json.readTree(respuesta.body());
    }

    private JsonNode consultar(String ruta) throws Exception {
        return enviar("GET", ruta, "", 200);
    }

    @Test
    void iniciaGratisSinCobrosDisponiblesCuandoFaltanPrecios() throws Exception {
        var plan = consultar("suscripcion");
        assertEquals("GRATIS", plan.get("plan").asString());
        assertEquals(1, plan.get("limite").asInt());
        assertEquals(1, plan.get("usuarios").asInt());
        assertEquals(0, plan.get("expedientes").asInt());
        // A-4: sin correo confirmado no hay prueba gratis.
        assertFalse(plan.get("pruebaDisponible").asBoolean());
        assertFalse(plan.get("disponible").asBoolean());

        String acceso = token;
        token = null;
        enviar("POST", "auth/verificar", "{\"token\":\"" + CorreosDePrueba.token(emisor, correo) + "\"}", 200);
        token = acceso;
        assertTrue(consultar("suscripcion").get("pruebaDisponible").asBoolean());
    }

    @Test
    void solicitudDeFirmaRequiereQuinceUsuariosYNoCambiaElPlan() throws Exception {
        String solicitud = """
                {"usuarios":%d,"mensaje":"Solicito información para el despacho."}
                """;
        enviar("POST", "suscripcion/firma", solicitud.formatted(14), 400);
        enviar("POST", "suscripcion/firma", solicitud.formatted(15), 204);
        assertEquals("GRATIS", consultar("suscripcion").get("plan").asString());
    }

    @Test
    void elAdministradorOcupaLaUnicaPlazaGratuita() throws Exception {
        enviar("POST", "usuarios", """
                {"nombre":"Luis","email":"luis@example.test","rol":"PROYECTISTA","passwordHash":"prueba-local"}
                """, 402);
        assertEquals(1, consultar("usuarios").size());
        assertEquals(1, consultar("suscripcion").get("usuarios").asInt());
    }

    @Test
    void cerrarLiberaUnCupoYReabrirTambienRequiereDisponibilidad() throws Exception {
        var cliente = enviar("POST", "clientes", """
                {"nombre":"Cliente de prueba","email":"cliente@example.test"}
                """, 201);
        var tipo = consultar("tipo-asunto").get(0).get("id");
        var etapa = consultar("etapas/tipo-asunto/" + tipo).get(0).get("id");
        String alta = """
                {"clienteId":%s,"tipoAsuntoId":%s,"etapaProcesalId":%s,"actoImpugnar":"Multa %d"}
                """;
        String primero = null;
        for (int i = 1; i <= 10; i++) {
            String cuerpo = alta.formatted(cliente.get("id"), tipo, etapa, i);
            var asunto = enviar("POST", "asuntos", cuerpo, 200);
            if (i == 1) primero = "asuntos/" + asunto.get("id");
        }
        String extra = alta.formatted(cliente.get("id"), tipo, etapa, 11);
        assertEquals(10, consultar("suscripcion").get("expedientes").asInt());
        enviar("POST", "asuntos", extra, 402);
        assertEquals(10, consultar("asuntos").size());

        enviar("PUT", primero, "{\"estado\":\"CERRADO\"}", 200);
        assertEquals(9, consultar("suscripcion").get("expedientes").asInt());
        var reemplazo = enviar("POST", "asuntos", extra, 200);
        enviar("PUT", primero, "{\"estado\":\"ACTIVO\"}", 402);
        assertEquals("CERRADO", consultar(primero).get("estado").asString());
        assertEquals(10, consultar("suscripcion").get("expedientes").asInt());

        enviar("PUT", "asuntos/" + reemplazo.get("id"), "{\"estado\":\"CERRADO\"}", 200);
        enviar("PUT", primero, "{\"estado\":\"ACTIVO\"}", 200);
        assertEquals("ACTIVO", consultar(primero).get("estado").asString());
        assertEquals(10, consultar("suscripcion").get("expedientes").asInt());
    }
}
