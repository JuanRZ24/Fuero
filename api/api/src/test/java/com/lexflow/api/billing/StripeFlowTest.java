package com.lexflow.api.billing;

import com.lexflow.api.CorreosDePrueba;
import com.lexflow.api.correo.EmisorCorreo;
import com.stripe.StripeClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.json.JsonMapper;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.*;
import java.net.http.*;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.doReturn;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(locations = "classpath:arranque.properties", properties = {
    "spring.datasource.url=jdbc:h2:mem:stripe;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "fuero.billing.enabled=true", "fuero.billing.live=false", "fuero.billing.key=sk_test_local",
    "fuero.billing.webhook=whsec_local", "fuero.billing.origin=http://localhost:5173",
    "fuero.billing.solo=price_solo", "fuero.billing.despacho=price_equipo", "fuero.billing.extra=price_extra"
})
class StripeFlowTest {
    @MockitoSpyBean StripeGateway gateway;
    @MockitoSpyBean EmisorCorreo emisor;
    @Autowired SubscriptionRepository subscriptions;
    @Autowired PruebaGratisRepository pruebas;
    @Autowired ReconciliacionSuscripciones reconciliacion;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @LocalServerPort int port;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();
    private final Set<String> clavesCliente = ConcurrentHashMap.newKeySet();
    private final Set<String> clavesCheckout = ConcurrentHashMap.newKeySet();
    private HttpServer server;
    private ExecutorService atencion;
    private volatile String state = "", checkout = "", cliente = "cus_demo";
    // Para las pruebas con dos despachos a la vez: cada uno necesita su propio cliente de Stripe.
    private volatile boolean clientePorDespacho;
    private volatile Runnable duranteStripe;
    private String token;

    @BeforeEach void start() throws Exception {
        clavesCliente.clear();
        clavesCheckout.clear();
        duranteStripe = null;
        clientePorDespacho = false;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        atencion = Executors.newFixedThreadPool(4);
        server.setExecutor(atencion);
        server.createContext("/v1/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String clave = exchange.getRequestHeaders().getFirst("Idempotency-Key");
            var response = switch (path) {
                case "/v1/customers" -> {
                    clavesCliente.add(String.valueOf(clave));
                    String id = clientePorDespacho && clave != null
                            ? "cus_" + clave.substring(clave.lastIndexOf('-') + 1) : cliente;
                    yield "{\"id\":\"" + id + "\",\"object\":\"customer\"}";
                }
                case "/v1/prices/price_solo", "/v1/prices/price_equipo", "/v1/prices/price_extra" -> """
                    {"active":true,"currency":"mxn","unit_amount":%d,
                    "recurring":{"interval":"month","interval_count":1,"usage_type":"licensed"}}
                    """.formatted(path.endsWith("solo") ? 24900 : path.endsWith("extra") ? 4000 : 79900);
                case "/v1/subscriptions" -> {
                    // Permite que otra petición del mismo despacho escriba mientras Stripe responde.
                    Runnable mientras = duranteStripe;
                    duranteStripe = null;
                    if (mientras != null) mientras.run();
                    yield """
                        {"object":"list","has_more":false,"data":[%s]}
                        """.formatted(state);
                }
                case "/v1/checkout/sessions" -> {
                    if ("GET".equals(exchange.getRequestMethod())) yield "{\"data\":[]}";
                    clavesCheckout.add(String.valueOf(clave));
                    checkout = URLDecoder.decode(new String(exchange.getRequestBody().readAllBytes(), UTF_8), UTF_8);
                    yield "{\"url\":\"https://checkout.stripe.com/demo\"}";
                }
                case "/v1/billing_portal/sessions" -> "{\"url\":\"https://billing.stripe.com/demo\"}";
                default -> "{}";
            };
            byte[] bytes = response.getBytes(UTF_8);
            exchange.getResponseHeaders().add("Content-Type","application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        var stripe = StripeClient.builder().setApiKey("sk_test_local").setMaxNetworkRetries(0)
                .setApiBase("http://127.0.0.1:" + server.getAddress().getPort()).build();
        doReturn(stripe).when(gateway).client();
    }

    @AfterEach void stop() {
        server.stop(0);
        atencion.shutdownNow();
        http.close();
    }

    private HttpRequest.Builder peticion(String path) {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + path))
                .header("Content-Type", "application/json");
        if (token != null) req.header("Authorization","Bearer " + token);
        return req;
    }

    private int estado(String path, String body) throws Exception {
        return http.send(peticion(path).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }

    private String post(String path, String body, int expected) throws Exception {
        var result = http.send(peticion(path).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, result.statusCode(), path);
        return result.body();
    }

    private String get(String path) throws Exception {
        var result = http.send(peticion(path).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, result.statusCode(), path);
        return result.body();
    }

    private String registrar(String email) throws Exception {
        token = null;
        return json.readTree(post("auth/registro", """
            {"nombreDespacho":"Demo","nombreAbogado":"Ana","email":"%s","password":"prueba-local"}
            """.formatted(email), 200)).get("token").asString();
    }

    /** La prueba gratis solo se concede a correos confirmados (A-4). */
    private String registrarYConfirmar(String email) throws Exception {
        String acceso = registrar(email);
        token = null;
        post("auth/verificar", "{\"token\":\"" + CorreosDePrueba.token(emisor, email) + "\"}", 200);
        return acceso;
    }

    private void notifyStripe() throws Exception {
        notificar("""
            {"type":"customer.subscription.updated","livemode":false,"data":{"object":{"customer":"cus_demo"}}}
            """);
    }

    /** El mismo aviso con identificador de evento, como lo manda Stripe de verdad. */
    private void notificarConId(String id, String customer) throws Exception {
        notificar("""
            {"id":"%s","type":"customer.subscription.updated","livemode":false,
             "data":{"object":{"customer":"%s"}}}
            """.formatted(id, customer));
    }

    private void notificar(String body) throws Exception {
        long ts = Instant.now().getEpochSecond();
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_local".getBytes(UTF_8),"HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal((ts+"."+body).getBytes(UTF_8)));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/suscripcion/webhook"))
                .header("Stripe-Signature", "t="+ts+",v1="+signature).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        assertEquals(204, http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    private Subscription saved() { return subscriptions.findByClienteStripe(cliente).orElseThrow(); }

    /** B-3: si se pierde la renovación, el despacho que paga no se queda en Gratis. */
    @Test void laReconciliacionRecuperaUnaRenovacionPerdida() throws Exception {
        cliente = "cus_renovacion";
        token = registrarYConfirmar("renovacion@example.test");
        post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200);
        String renovada = """
            {"id":"sub_renueva","status":"active","items":{"data":[
            {"price":{"id":"price_solo"},"current_period_end":%d}]}}
            """;
        state = renovada.formatted(Instant.now().plusSeconds(3600).getEpochSecond());
        notificarConId("evt_renovacion", cliente);
        assertEquals("SOLO", saved().vigente());

        // Se pierde el aviso de la renovación: la fila local se queda con el periodo anterior.
        jdbc.update("UPDATE suscripciones SET fin_periodo = ? WHERE despacho_id = ?",
                java.sql.Timestamp.from(Instant.now().minusSeconds(600)), saved().despachoId);
        assertEquals("GRATIS", saved().vigente(), "así quedaba el cliente que sí paga");

        // Stripe sí tiene la renovación: la tarea periódica la recupera.
        state = renovada.formatted(Instant.now().plusSeconds(7200).getEpochSecond());
        reconciliacion.revisarPeriodosVencidos();
        assertEquals("SOLO", saved().vigente());
    }

    /** B-2: reenviar un evento firmado ya no repite la consulta a Stripe ni el bloqueo de la fila. */
    @Test void elWebhookNoRepiteElTrabajoDeUnEventoReenviado() throws Exception {
        cliente = "cus_evento";
        token = registrarYConfirmar("evento@example.test");
        post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200);
        org.mockito.Mockito.clearInvocations(gateway);

        notificarConId("evt_repetido", cliente);
        notificarConId("evt_repetido", cliente);
        notificarConId("evt_repetido", cliente);
        org.mockito.Mockito.verify(gateway, org.mockito.Mockito.times(1)).current(cliente);

        // Un evento distinto sí se atiende.
        notificarConId("evt_siguiente", cliente);
        org.mockito.Mockito.verify(gateway, org.mockito.Mockito.times(2)).current(cliente);
    }

    @Test void checkoutPruebaRenovacionYCancelacion() throws Exception {
        token = registrarYConfirmar("stripe@example.test");
        String endpoint = "suscripcion/checkout";
        String team = "{\"plan\":\"DESPACHO\",\"extras\":2}";
        post(endpoint, "{\"plan\":\"SOLO\",\"extras\":2}",400);
        assertTrue(post(endpoint, team,200).contains("checkout.stripe.com"));
        assertTrue(checkout.contains("line_items[1][quantity]=2"));
        assertTrue(checkout.contains("subscription_data[trial_period_days]=30"));
        assertEquals("GRATIS", saved().vigente());
        state = """
            {"id":"sub_local","status":"trialing","items":{"data":[
            {"price":{"id":"price_equipo"},"current_period_end":%d},{"price":{"id":"price_extra"},"quantity":2}]}}
            """.formatted(Instant.now().plusSeconds(3600).getEpochSecond());
        notifyStripe();
        notifyStripe();
        assertEquals("DESPACHO",saved().vigente());
        assertEquals(7,saved().limite());
        post(endpoint,team,409);
        assertTrue(post("suscripcion/portal","",200).contains("billing.stripe.com"));
        state = state.replace("trialing","active");
        notifyStripe();
        assertEquals("active",saved().estado);
        state = state.replace("active","past_due");
        notifyStripe();
        assertEquals("GRATIS",saved().vigente());
        state = "";
        notifyStripe();
        assertEquals("canceled",saved().estado);
        post(endpoint,"{\"plan\":\"SOLO\"}",200);
        assertTrue(checkout.contains("price_solo"));
        assertFalse(checkout.contains("trial_period_days"));
    }

    @Test void elResumenNoRetieneLaFilaMientrasConsultaAStripe() throws Exception {
        cliente = "cus_sin_bloqueo";
        token = registrar("sin-bloqueo@example.test");
        post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200);
        var paralela = new CompletableFuture<Integer>();
        // Mientras Stripe contesta el resumen, el mismo despacho debe poder escribir su fila.
        duranteStripe = () -> {
            try {
                paralela.complete(estado("suscripcion/firma", """
                    {"usuarios":20,"mensaje":"Solicito cotizacion del plan Firma."}"""));
            } catch (Exception e) {
                paralela.completeExceptionally(e);
            }
        };
        assertEquals("GRATIS", json.readTree(get("suscripcion")).get("plan").asString());
        assertEquals(204, paralela.get(20, SECONDS), "la fila seguía bloqueada durante la llamada a Stripe");
        // Al escribir se relee la fila, así que el resumen no pisa la solicitud concurrente.
        assertEquals(20, saved().usuariosFirma);
    }

    @Test void dosCheckoutSimultaneosNoDuplicanClienteNiSesion() throws Exception {
        cliente = "cus_paralelo";
        token = registrarYConfirmar("paralelo@example.test");
        var hilos = Executors.newFixedThreadPool(2);
        try {
            var primera = hilos.submit(() -> post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200));
            var segunda = hilos.submit(() -> post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200));
            assertTrue(primera.get(30, SECONDS).contains("checkout.stripe.com"));
            assertTrue(segunda.get(30, SECONDS).contains("checkout.stripe.com"));
        } finally {
            hilos.shutdownNow();
        }
        assertEquals(1, clavesCliente.size(), "cada cliente se crea con una sola clave de idempotencia");
        assertEquals(1, clavesCheckout.size(), "cada checkout se crea con una sola clave de idempotencia");
        assertTrue(clavesCliente.stream().noneMatch("null"::equals));
        assertEquals(cliente, saved().clienteStripe);
        assertEquals(1, pruebas.findAll().stream()
                .filter(p -> p.despachoId.equals(saved().despachoId)).count());
    }

    /** M-1: dos despachos con el mismo buzón no pueden apartar la prueba a la vez. */
    @Test void dosDespachosNoApartanLaMismaPruebaALaVez() throws Exception {
        clientePorDespacho = true;
        String primero = registrarYConfirmar("concurrente@gmail.com");
        String segundo = registrarYConfirmar("concurr.ente+dos@googlemail.com");
        var hilos = Executors.newFixedThreadPool(2);
        try {
            var unaOtra = hilos.invokeAll(java.util.List.of(
                    tarea(primero), tarea(segundo)));
            for (var resultado : unaOtra) assertEquals(200, resultado.get(30, SECONDS));
        } finally {
            hilos.shutdownNow();
        }
        // Normalizan al mismo buzón: una sola reserva y una sola sesión con prueba.
        assertEquals(1, pruebas.findAll().stream().filter(p -> "concurrente@gmail.com".equals(p.correo)).count());
        assertEquals(1, clavesCheckout.stream().filter(c -> c.endsWith("-prueba")).count(),
                "solo un despacho debe estrenar la prueba: " + clavesCheckout);
    }

    private Callable<Integer> tarea(String acceso) {
        return () -> {
            var peticion = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/suscripcion/checkout"))
                    .header("Content-Type", "application/json").header("Authorization", "Bearer " + acceso)
                    .POST(HttpRequest.BodyPublishers.ofString("{\"plan\":\"SOLO\"}")).build();
            return http.send(peticion, HttpResponse.BodyHandlers.discarding()).statusCode();
        };
    }

    @Test void laPruebaGratisNoSeRepiteAlRegistrarOtroDespacho() throws Exception {
        cliente = "cus_prueba_uno";
        token = registrarYConfirmar("ana.prueba@gmail.com");
        post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200);
        assertTrue(checkout.contains("subscription_data[trial_period_days]=30"));
        // Reintentar con el mismo despacho no gasta la prueba.
        post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200);
        assertTrue(checkout.contains("subscription_data[trial_period_days]=30"));

        // Mismo buzón con punto y etiqueta: el despacho nuevo ya no tiene prueba.
        cliente = "cus_prueba_dos";
        // M-2: googlemail.com es el mismo buzón que gmail.com.
        token = registrarYConfirmar("anaprueba+despacho2@googlemail.com");
        assertFalse(json.readTree(get("suscripcion")).get("pruebaDisponible").asBoolean());
        post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200);
        assertFalse(checkout.contains("trial_period_days"));

        // Límite conocido: un correo distinto, confirmado, sí estrena su propia prueba.
        cliente = "cus_prueba_tres";
        token = registrarYConfirmar("otra.prueba@example.test");
        assertTrue(json.readTree(get("suscripcion")).get("pruebaDisponible").asBoolean());
        post("suscripcion/checkout", "{\"plan\":\"SOLO\"}", 200);
        assertTrue(checkout.contains("subscription_data[trial_period_days]=30"));
    }
}
