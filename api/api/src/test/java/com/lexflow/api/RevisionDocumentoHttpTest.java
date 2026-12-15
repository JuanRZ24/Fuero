package com.lexflow.api;

import com.lexflow.api.service.StorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:arranque.properties", properties =
        "spring.datasource.url=jdbc:h2:mem:revision;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE")
class RevisionDocumentoHttpTest {
    @LocalServerPort int port;
    @MockitoBean StorageService almacenamiento;
    private final HttpClient cliente = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();
    private String token;

    @AfterEach
    void cerrarCliente() {
        cliente.close();
    }

    private JsonNode enviar(String metodo, String ruta, String tipo, String cuerpo, int esperado) throws Exception {
        var solicitud = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + ruta))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", tipo)
                .method(metodo, HttpRequest.BodyPublishers.ofString(cuerpo));
        if (token != null) solicitud.header("Authorization", "Bearer " + token);
        var respuesta = cliente.send(solicitud.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(esperado, respuesta.statusCode(), metodo + " " + ruta);
        return respuesta.body().isBlank() ? json.createObjectNode() : json.readTree(respuesta.body());
    }

    private JsonNode consultar(String ruta) throws Exception {
        return enviar("GET", ruta, "application/json", "", 200);
    }

    private JsonNode abrirAsunto() throws Exception {
        token = enviar("POST", "auth/registro", "application/json", """
                {"nombreDespacho":"Despacho demo","nombreAbogado":"Ana",
                 "email":"revision@example.test","password":"prueba-local"}
                """, 200).get("token").asString();
        var contacto = enviar("POST", "clientes", "application/json", """
                {"nombre":"Cliente demo","email":"contacto@example.test"}
                """, 201);
        var tipo = consultar("tipo-asunto").get(0).get("id");
        var etapa = consultar("etapas/tipo-asunto/" + tipo).get(0).get("id");
        return enviar("POST", "asuntos", "application/json", """
                {"clienteId":%s,"tipoAsuntoId":%s,"etapaProcesalId":%s,"actoImpugnar":"Multa"}
                """.formatted(contacto.get("id"), tipo, etapa), 200);
    }

    private JsonNode subirDocumento(JsonNode asunto) throws Exception {
        var cuerpo = String.join("\r\n",
                "--fuero-test", "Content-Disposition: form-data; name=\"asuntoId\"", "", asunto.get("id").toString(),
                "--fuero-test", "Content-Disposition: form-data; name=\"etapaId\"", "", asunto.get("etapaProcesalId").toString(),
                "--fuero-test", "Content-Disposition: form-data; name=\"archivo\"; filename=\"escrito.txt\"",
                "Content-Type: text/plain", "", "Escrito de prueba", "--fuero-test--", "");
        return enviar("POST", "documentos", "multipart/form-data; boundary=fuero-test", cuerpo, 201);
    }

    private void cambiarEstado(String ruta, String estado, String observaciones, int esperado) throws Exception {
        var cuerpo = json.writeValueAsString(Map.of("estado", estado, "observaciones", observaciones));
        enviar("PUT", ruta + "/estado", "application/json", cuerpo, esperado);
    }

    @Test
    void revisaCorrigeYApruebaSinDuplicarElHistorial() throws Exception {
        var asunto = abrirAsunto();
        String archivo = "prueba/escrito.txt";
        String descarga = "https://almacenamiento.example.test/escrito.txt";
        when(almacenamiento.uploadFile(any(MultipartFile.class), eq(asunto.get("id").asLong())))
                .thenReturn(archivo, "prueba/correccion");
        when(almacenamiento.generateTemporaryDownloadUrl(archivo)).thenReturn(descarga + "?original");
        when(almacenamiento.generateTemporaryDownloadUrl("prueba/correccion")).thenReturn(descarga);

        var documento = subirDocumento(asunto);
        String ruta = "documentos/" + documento.get("id");
        assertEquals("PENDIENTE", documento.get("estadoRevision").asString());
        var inicial = consultar(ruta + "/historial");
        assertEquals(1, inicial.size());
        assertEquals("PENDIENTE", inicial.at("/0/estadoNuevo").asString());
        cambiarEstado(ruta, "APROBADO", "Aprobación anticipada", 409);
        assertEquals("PENDIENTE", consultar(ruta).get("estadoRevision").asString());
        assertEquals(inicial, consultar(ruta + "/historial"));

        var estados = List.of("PENDIENTE", "EN_REVISION", "RECHAZADO", "CORRECCION", "EN_REVISION", "APROBADO");
        var notas = List.of("", "Primera revisión", "Falta firma", "Firma incorporada", "Segunda revisión", "Conforme");
        for (int i = 1; i < estados.size(); i++) {
            if (estados.get(i - 1).equals("CORRECCION")) {
                var cuerpo = String.join("\r\n",
                        "--fuero-test", "Content-Disposition: form-data; name=\"observaciones\"", "", notas.get(i),
                        "--fuero-test", "Content-Disposition: form-data; name=\"archivo\"; filename=\"escrito.txt\"",
                        "Content-Type: text/plain", "", "Correccion", "--fuero-test--", "");
                enviar("POST", ruta + "/correccion", "multipart/form-data; boundary=fuero-test; charset=UTF-8", cuerpo, 200);
            } else {
                cambiarEstado(ruta, estados.get(i), notas.get(i), 204);
            }
            assertEquals(estados.get(i), consultar(ruta).get("estadoRevision").asString());
        }
        var historial = consultar(ruta + "/historial");
        assertEquals(estados.size(), historial.size());
        LocalDateTime anterior = LocalDateTime.MIN;
        for (int i = 0; i < estados.size(); i++) {
            var evento = historial.get(i);
            assertEquals(estados.get(i), evento.get("estadoNuevo").asString());
            assertEquals("Ana", evento.get("nombreUsuario").asString());
            var fecha = LocalDateTime.parse(evento.get("fechaCambio").asString());
            assertFalse(fecha.isBefore(anterior));
            anterior = fecha;
            if (i > 0) assertEquals(notas.get(i), evento.get("observaciones").asString());
        }

        cambiarEstado(ruta, "APROBADO", "Conforme", 204);
        assertEquals(historial, consultar(ruta + "/historial"));
        var detalle = consultar(ruta);
        assertEquals("APROBADO", detalle.get("estadoRevision").asString());
        assertEquals("escrito.txt", detalle.get("nombre").asString());
        assertEquals(asunto.get("id"), detalle.get("asuntoId"));
        assertEquals(descarga, consultar(ruta + "/descargar").get("url").asString());
        assertEquals(descarga + "?original", consultar(ruta + "/historial/" + inicial.at("/0/id")
                + "/descargar").get("url").asString());
        cambiarEstado(ruta, "CORRECCION", "No permitido", 409);
        enviar("DELETE", "asuntos/" + asunto.get("id"), "application/json", "", 204);
        org.mockito.Mockito.verify(almacenamiento).deleteFile(archivo);
        org.mockito.Mockito.verify(almacenamiento).deleteFile("prueba/correccion");
    }
}
