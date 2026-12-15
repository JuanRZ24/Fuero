package com.lexflow.api;

import com.lexflow.api.security.TenantContext;
import com.lexflow.api.service.StorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.mock.web.MockMultipartFile;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Optativa. Levanta un proceso local desechable sin utilizar las credenciales de la aplicación. */
class MinioLocalIT {
    @Test
    void conservaDosArchivosConElMismoNombre(@TempDir Path directorio) throws Exception {
        String ejecutable = System.getenv("FUERO_MINIO_BIN");
        assertNotNull(ejecutable, "Indica la ruta de MinIO en FUERO_MINIO_BIN");
        String direccion;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            direccion = "127.0.0.1:" + socket.getLocalPort();
        }
        String endpoint = "http://" + direccion;
        String clave = UUID.randomUUID().toString();
        var proceso = new ProcessBuilder(Path.of(ejecutable).toAbsolutePath().toString(),
                "server", "datos", "--address", direccion).directory(directorio.toFile());
        proceso.environment().put("MINIO_ROOT_USER", "fuero-local");
        proceso.environment().put("MINIO_ROOT_PASSWORD", clave);
        proceso.environment().put("MINIO_BROWSER", "off");
        proceso.redirectErrorStream(true).redirectOutput(directorio.resolve("minio.log").toFile());
        var servidor = proceso.start();
        try (var http = HttpClient.newHttpClient()) {
            esperarMinio(servidor, http, endpoint);
            var app = new SpringApplication(com.lexflow.api.security.S3Config.class, StorageService.class);
            app.setWebApplicationType(WebApplicationType.NONE);
            try (var ctx = app.run("--spring.config.location=classpath:arranque.properties",
                    "--cloud.aws.s3.endpoint=" + endpoint, "--cloud.aws.s3.access-key=fuero-local",
                    "--cloud.aws.s3.secret-key=" + clave, "--cloud.aws.s3.bucket-name=fuero-local")) {
                var s3 = ctx.getBean(S3Client.class);
                s3.createBucket(b -> b.bucket("fuero-local"));
                var storage = ctx.getBean(StorageService.class);
                TenantContext.setCurrentTenant(1L);
                String uno = subir(storage, "original");
                String dos = subir(storage, "corregido");
                assertNotEquals(uno, dos);
                assertEquals("original", descargar(http, storage, uno));
                assertEquals("corregido", descargar(http, storage, dos));
                storage.deleteFile(uno);
                storage.deleteFile(dos);
                assertTrue(s3.listObjectsV2(b -> b.bucket("fuero-local")).contents().isEmpty());
            }
        } finally {
            TenantContext.clear();
            servidor.destroy();
            if (!servidor.waitFor(5, TimeUnit.SECONDS)) servidor.destroyForcibly().waitFor();
        }
    }

    private void esperarMinio(Process proceso, HttpClient http, String endpoint) throws Exception {
        var peticion = HttpRequest.newBuilder(URI.create(endpoint + "/minio/health/ready"))
                .timeout(Duration.ofSeconds(2)).build();
        for (int i = 0; i < 100; i++) {
            assertTrue(proceso.isAlive(), "El proceso temporal de MinIO terminó durante el arranque");
            try {
                if (http.send(peticion, HttpResponse.BodyHandlers.discarding()).statusCode() == 200) return;
            } catch (java.io.IOException iniciando) {
                // Todavía no escucha en el puerto local.
            }
            Thread.sleep(200);
        }
        fail("MinIO no estuvo listo a tiempo");
    }

    private String subir(StorageService storage, String texto) {
        return storage.uploadFile(new MockMultipartFile("archivo", "escrito.txt", "text/plain",
                texto.getBytes(java.nio.charset.StandardCharsets.UTF_8)), 1L);
    }

    private String descargar(HttpClient http, StorageService storage, String ruta) throws Exception {
        var url = URI.create(storage.generateTemporaryDownloadUrl(ruta));
        assertEquals("127.0.0.1", url.getHost());
        var respuesta = http.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, respuesta.statusCode());
        return respuesta.body();
    }
}
