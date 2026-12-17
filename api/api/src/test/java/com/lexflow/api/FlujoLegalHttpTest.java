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
    void kanbanConservaElEstadoAlRecargar() throws Exception {
        token = enviar("POST", "auth/registro", registro("kanban@example.test"), 200).get("token").asString();
        var usuario = consultar("usuarios").get(0);
        var cliente = enviar("POST", "clientes", """
                {"nombre":"Cliente Kanban","email":"tablero@example.test"}
                """, 201);
        var tipo = consultar("tipo-asunto").get(0).get("id");
        var etapa = consultar("etapas/tipo-asunto/" + tipo).get(0).get("id");
        var asunto = enviar("POST", "asuntos", """
                {"clienteId":%s,"tipoAsuntoId":%s,"etapaProcesalId":%s,"actoImpugnar":"Multa"}
                """.formatted(cliente.get("id"), tipo, etapa), 200);
        var tarea = enviar("POST", "tareas", """
                {"titulo":"Revisar","asuntoId":%s,"usuarioAsignadoId":%s}
                """.formatted(asunto.get("id"), usuario.get("id")), 201);
        assertEquals("PENDIENTE", tarea.get("estado").asString());
        String ruta = "tareas/" + tarea.get("id");
        for (String estado : new String[]{"EN_PROGRESO", "COMPLETADA", "COMPLETADA", "PENDIENTE"}) {
            enviar("PUT", ruta + "/estado", json.writeValueAsString(java.util.Map.of("estado", estado)), 204);
            var detalle = consultar(ruta);
            assertEquals(estado, detalle.get("estado").asString());
            assertEquals(usuario.get("id"), detalle.at("/usuarioAsignado/id"));
            assertEquals(estado, consultar("tareas").get(0).get("estado").asString());
        }
        enviar("PUT", ruta + "/estado", "{}", 400);
        enviar("PUT", ruta + "/estado", "{\"estado\":\"OTRO\"}", 400);
        enviar("PUT", "tareas/99999/estado", "{\"estado\":\"COMPLETADA\"}", 404);
        assertEquals("PENDIENTE", consultar(ruta).get("estado").asString());
    }

    @Test
    void edicionParcialDeContactoYConflictoDeCorreo() throws Exception {
        token = enviar("POST", "auth/registro", registro("contactos@example.test"), 200).get("token").asString();
        var alta = enviar("POST", "clientes", """
                {"nombre":"Original","email":"anterior@example.test","telefono":"123"}
                """, 201);
        String ruta = "clientes/" + alta.get("id");
        enviar("PUT", ruta, """
                {"email":"nuevo@example.test","telefono":"456"}
                """, 200);
        var actualizado = consultar(ruta);
        assertEquals("Original", actualizado.get("nombre").asString());
        assertEquals("nuevo@example.test", actualizado.get("email").asString());
        assertEquals("456", actualizado.get("telefono").asString());
        enviar("POST", "clientes", """
                {"nombre":"Otro","email":"ocupado@example.test"}
                """, 201);
        enviar("PUT", ruta, """
                {"nombre":"Cambio","email":"ocupado@example.test","telefono":"789"}
                """, 409);
        enviar("PUT", ruta, "{\"email\":\"  \"}", 400);
        enviar("PUT", ruta, "{\"nombre\":\"\"}", 400);
        assertEquals(actualizado, consultar(ruta));
    }

    @Test
    void conservaObligatoriedadDeCadaCampo() throws Exception {
        token = enviar("POST", "auth/registro", registro("plantillas@example.test"), 200).get("token").asString();
        var plantilla = enviar("POST", "plantillas", """
                {"nombre":"Cobro","campos":[
                    {"nombreKey":"monto","nombreLabel":"Monto","tipo":"NUMERO","requerido":true},
                    {"nombreKey":"nota","nombreLabel":"Nota","tipo":"TEXTO","requerido":false}
                ]}
                """, 200);
        var campos = consultar("plantillas/" + plantilla.get("id")).get("campos");
        assertEquals(2, campos.size());
        var valores = new java.util.HashMap<String, Boolean>();
        for (var campo : campos) {
            valores.put(campo.get("nombreKey").asString(), campo.get("requerido").asBoolean());
        }
        assertEquals(java.util.Map.of("monto", true, "nota", false), valores);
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
        // A-2: el alta de despachos solo ocurre en el registro, que también crea su administrador.
        // Ya no hay manejador para POST: la petición se rechaza antes de llegar al controlador.
        enviar("POST", "despachos", "{\"nombre\":\"Otra sede\"}", 403);
        var propios = consultar("despachos");
        assertEquals(1, propios.size(), "la lista debe traer solo el despacho del token");
        long propio = propios.get(0).get("id").asLong();
        assertEquals("Despacho demo", propios.get(0).get("nombre").asString());
        assertFalse(propios.get(0).has("carpetaDriveId"), propios.get(0).toString());
        assertEquals("Despacho demo", consultar("despachos/" + propio).get("nombre").asString());

        // El despacho de otro cliente no se lee ni se lista, aunque se adivine su identificador.
        String ajeno = registro("ajeno@example.test");
        token = null;
        enviar("POST", "auth/registro", ajeno, 200);
        token = alta.get("token").asString();
        enviar("GET", "despachos/" + (propio + 1), "", 403);
        enviar("GET", "despachos/" + (propio - 1), "", 403);
        assertEquals(1, consultar("despachos").size());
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
        enviar("PUT", ruta, "{\"estado\":\"INVALIDO\"}", 400);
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
