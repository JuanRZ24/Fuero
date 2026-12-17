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

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource("classpath:arranque.properties")
class ApiApplicationTests {

	/** M-4: el esquema era el inventario completo de la API y estaba abierto a cualquiera. */
	@Test
	void noPublicaLaDocumentacion(@LocalServerPort int puerto) throws Exception {
		try (var client = HttpClient.newHttpClient()) {
			for (String ruta : new String[]{"/v3/api-docs", "/swagger-ui/index.html", "/swagger-ui.html"}) {
				var uri = URI.create("http://127.0.0.1:" + puerto + ruta);
				var respuesta = client.send(HttpRequest.newBuilder(uri).build(),
						HttpResponse.BodyHandlers.ofString());
				assertNotEquals(200, respuesta.statusCode(), ruta);
				assertFalse(respuesta.body().contains("\"openapi\""), ruta);
			}
		}
	}

	@Test
	void arranqueInicializaCatalogos(@Autowired TipoAsuntoRepository tipos,
	                                @Autowired EtapaProcesalRepository etapas) {
		assertEquals(1L, tipos.count());
		assertEquals(6L, etapas.count());
	}

}
