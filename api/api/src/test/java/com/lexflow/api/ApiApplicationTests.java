package com.lexflow.api;

import com.lexflow.api.repository.EtapaProcesalRepository;
import com.lexflow.api.repository.TipoAsuntoRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource("classpath:arranque.properties")
class ApiApplicationTests {

	@Test
	void publicaDocumentacion(@LocalServerPort int puerto) throws Exception {
		var uri = URI.create("http://127.0.0.1:" + puerto + "/v3/api-docs");
		try (var client = HttpClient.newHttpClient()) {
			var respuesta = client.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
			assertEquals(200, respuesta.statusCode());
			assertTrue(respuesta.body().contains("\"openapi\""));
		}
	}

	@Test
	void arranqueInicializaCatalogos(@Autowired TipoAsuntoRepository tipos,
	                                @Autowired EtapaProcesalRepository etapas) {
		assertEquals(1L, tipos.count());
		assertEquals(6L, etapas.count());
	}

}
