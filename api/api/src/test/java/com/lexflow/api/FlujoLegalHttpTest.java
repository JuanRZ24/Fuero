package com.lexflow.api;

import com.lexflow.api.repository.DespachoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:arranque.properties", properties =
        "spring.datasource.url=jdbc:h2:mem:flujo;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
class FlujoLegalHttpTest {
    @LocalServerPort int port;
    @Autowired DespachoRepository despachos;
    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient client = HttpClient.newHttpClient();
    private String token;

    @org.junit.jupiter.api.AfterEach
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
        return respuesta.body().isBlank() ? json.createObjectNode() : json.readTree(respuesta.body());
    }

    private JsonNode consultar(String ruta) throws Exception {
        return enviar("GET", ruta, "", 200);
    }

    private String registro(String correo) {
        return """
                {"nombreDespacho":"Despacho demo","nombreAbogado":"Ana","email":"%s","password":"prueba-local"}
                """.formatted(correo);
    }

    @Test
    void registroAtomicoYAltaDirecta() throws Exception {
        long inicial = despachos.count();
        enviar("POST", "auth/registro", "{}", 400);
        String solicitud = registro("alta@example.test");
        var alta = enviar("POST", "auth/registro", solicitud, 200);
        assertEquals("ADMINISTRADOR", alta.get("rol").asString());
        enviar("POST", "auth/registro", solicitud, 409);
        assertEquals(inicial + 1, despachos.count());
        token = alta.get("token").asString();
        assertEquals("Ana", consultar("usuarios").get(0).get("nombre").asString());
        var sede = enviar("POST", "despachos", """
                {"nombre":"Otra sede"}
                """, 201);
        assertEquals("Otra sede", consultar("despachos/" + sede.get("id")).get("nombre").asString());
    }

    @Test
    void registroIngresoMovimientoCierreYReapertura() throws Exception {
        enviar("POST", "auth/registro", registro("flujo@example.test"), 200);
        token = enviar("POST", "auth/login", """
                {"email":"flujo@example.test","password":"prueba-local"}
                """, 200).get("token").asString();
        var cliente = enviar("POST", "clientes", """
                {"nombre":"Cliente demo","email":"cliente@example.test"}
                """, 201);
        var tipo = consultar("tipo-asunto").get(0).get("id");
        var etapas = consultar("etapas/tipo-asunto/" + tipo);
        var alta = enviar("POST", "asuntos", """
                {"clienteId":%s,"tipoAsuntoId":%s,"etapaProcesalId":%s,"actoImpugnar":"Multa",
                 "descripcion":"Prueba","camposDinamicos":{"monto":10,"moneda":"MXN"}}
                """.formatted(cliente.get("id"), tipo, etapas.get(0).get("id")), 200);
        String ruta = "asuntos/" + alta.get("id");
        assertEquals("ACTIVO", consultar(ruta).get("estado").asString());
        enviar("POST", "movimientos", """
                {"asuntoId":%s,"titulo":"Acuerdo","descripcion":"Recibido",
                 "fechaMovimiento":"2026-12-14T13:45:12","fechaVencimiento":"2027-01-20"}
                """.formatted(alta.get("id")), 201);
        var movimiento = consultar("movimientos/asunto/" + alta.get("id")).get(0);
        assertEquals("2026-12-14T13:45:12", movimiento.get("fechaMovimiento").asString());
        assertEquals("2027-01-20", movimiento.get("fechaVencimiento").asString());
        assertEquals("flujo@example.test", movimiento.get("nombreCreador").asString());
        assertEquals("Acuerdo", movimiento.get("titulo").asString());
        enviar("PUT", ruta, """
                {"etapaProcesalId":%s,"camposDinamicos":{"monto":20}}
                """.formatted(etapas.get(1).get("id")), 200);
        var editado = consultar(ruta);
        assertEquals("Prueba", editado.get("descripcion").asString());
        assertEquals(etapas.get(1).get("id"), editado.get("etapaProcesalId"));
        assertEquals(20, editado.at("/camposDinamicos/monto").asInt());
        assertEquals("MXN", editado.at("/camposDinamicos/moneda").asString());
        enviar("PUT", ruta, "{\"estado\":\"CERRADO\"}", 200);
        assertEquals("CERRADO", consultar(ruta).get("estado").asString());
        enviar("PUT", ruta, "{\"estado\":\"ACTIVO\"}", 200);
        assertEquals("ACTIVO", consultar(ruta).get("estado").asString());
        assertEquals(1, consultar("movimientos/asunto/" + alta.get("id")).size());
    }
}
