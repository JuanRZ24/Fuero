package com.lexflow.api.billing;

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
import static java.nio.charset.StandardCharsets.UTF_8;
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
    @Autowired SubscriptionRepository subscriptions;
    @LocalServerPort int port;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper json = JsonMapper.builder().build();
    private HttpServer server;
    private volatile String state = "", checkout = "";
    private String token;

    @BeforeEach void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            var response = switch (path) {
                case "/v1/customers" -> "{\"id\":\"cus_demo\",\"object\":\"customer\"}";
                case "/v1/prices/price_solo", "/v1/prices/price_equipo", "/v1/prices/price_extra" -> """
                    {"active":true,"currency":"mxn","unit_amount":%d,
                    "recurring":{"interval":"month","interval_count":1,"usage_type":"licensed"}}
                    """.formatted(path.endsWith("solo") ? 24900 : path.endsWith("extra") ? 4000 : 79900);
                case "/v1/subscriptions" -> """
                    {"object":"list","has_more":false,"data":[%s]}
                    """.formatted(state);
                case "/v1/checkout/sessions" -> {
                    if ("GET".equals(exchange.getRequestMethod())) yield "{\"data\":[]}";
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
        http.close();
    }

    private String post(String path, String body, int expected) throws Exception {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/" + path))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        if (token != null) req.header("Authorization","Bearer " + token);
        var result = http.send(req.build(),HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, result.statusCode(), path);
        return result.body();
    }

    private void notifyStripe() throws Exception {
        String body = """
            {"type":"customer.subscription.updated","livemode":false,"data":{"object":{"customer":"cus_demo"}}}
            """;
        long ts = Instant.now().getEpochSecond();
        var mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_local".getBytes(UTF_8),"HmacSHA256"));
        String signature = HexFormat.of().formatHex(mac.doFinal((ts+"."+body).getBytes(UTF_8)));
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/suscripcion/webhook"))
                .header("Stripe-Signature", "t="+ts+",v1="+signature).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        assertEquals(204, http.send(request,HttpResponse.BodyHandlers.discarding()).statusCode());
    }

    private Subscription saved() { return subscriptions.findByClienteStripe("cus_demo").orElseThrow(); }

    @Test void checkoutPruebaRenovacionYCancelacion() throws Exception {
        token = json.readTree(post("auth/registro", """
            {"nombreDespacho":"Demo","nombreAbogado":"Ana","email":"stripe@example.test","password":"prueba-local"}
            """,200)).get("token").asString();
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
}
