package com.lexflow.api;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** M-4: con la documentación encendida en desarrollo, sigue exigiendo autenticación. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:arranque.properties", properties = {
        "spring.datasource.url=jdbc:h2:mem:docs;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        "springdoc.api-docs.enabled=true",
        "springdoc.swagger-ui.enabled=true"
})
class DocumentacionHttpTest {
    @LocalServerPort int port;

    @Test
    void elEsquemaExigeAutenticacionAunqueEsteEncendido() throws Exception {
        var uri = URI.create("http://127.0.0.1:" + port + "/v3/api-docs");
        try (var client = HttpClient.newHttpClient()) {
            var anonima = client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
            assertNotEquals(200, anonima.statusCode());
            assertFalse(anonima.body().contains("\"openapi\""));

            var registro = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/auth/registro"))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"nombreDespacho":"Docs","nombreAbogado":"Ana",
                             "email":"docs-%s@example.test","password":"prueba-local"}
                            """.formatted(UUID.randomUUID()))).build();
            String token = JsonMapper.builder().build()
                    .readTree(client.send(registro, HttpResponse.BodyHandlers.ofString()).body())
                    .get("token").asString();

            var conToken = client.send(HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + token)
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, conToken.statusCode());
            assertTrue(conToken.body().contains("\"openapi\""));
        }
    }
}
