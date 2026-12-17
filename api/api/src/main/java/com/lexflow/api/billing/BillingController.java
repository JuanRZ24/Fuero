package com.lexflow.api.billing;

import com.stripe.exception.StripeException;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.net.Webhook;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/suscripcion")
public class BillingController {
    private final BillingService billing;
    private final BillingConfig config;
    private final JsonMapper json;
    private final EventosProcesados eventos;
    public record Checkout(String plan, Integer extras) {}
    public record Firma(int usuarios, String mensaje) {}

    @GetMapping
    public BillingService.Summary summary(Principal user) throws StripeException {
        return billing.summary(user.getName());
    }

    @PostMapping("/checkout")
    public Map<String,String> checkout(@RequestBody Checkout body, Principal user) throws StripeException {
        return billing.checkout(body.plan(), body.extras() == null ? 0 : body.extras(), user.getName());
    }

    @PostMapping("/portal")
    public Map<String,String> portal() throws StripeException { return billing.portal(); }

    @PostMapping("/firma")
    @ResponseStatus(NO_CONTENT)
    public void firma(@RequestBody Firma body, Principal user) {
        billing.requestQuote(body.usuarios(), body.mensaje(), user.getName());
    }

    // El cuerpo se recibe en bytes y se decodifica a UTF-8 aquí: así la verificación de la firma
    // no depende del juego de caracteres que elija el convertidor de mensajes.
    @PostMapping("/webhook")
    @ResponseStatus(NO_CONTENT)
    public void webhook(@RequestBody byte[] cuerpo, @RequestHeader("Stripe-Signature") String signature)
            throws StripeException {
        if (!config.ready()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        String raw = new String(cuerpo, StandardCharsets.UTF_8);
        try {
            Webhook.Signature.verifyHeader(raw, signature, config.getWebhook(), 300);
        } catch (SignatureVerificationException | IllegalArgumentException e) {
            throw new ResponseStatusException(BAD_REQUEST);
        }
        var event = json.readTree(raw);
        if (event.path("livemode").asBoolean() != config.isLive()) throw new ResponseStatusException(BAD_REQUEST);
        // Un reenvío del mismo evento dentro de la ventana de firma no vuelve a consultar a Stripe
        // ni a bloquear la fila del despacho.
        if (!eventos.esNuevo(event.path("id").asString(""))) return;
        var type = event.path("type").asString("");
        if (type.startsWith("customer.subscription.") || type.equals("checkout.session.completed")
                || type.equals("invoice.paid") || type.equals("invoice.payment_failed")) {
            String customer = event.at("/data/object/customer").asString("");
            if (customer.isBlank()) throw new ResponseStatusException(BAD_REQUEST);
            billing.webhook(customer);
        }
    }

    @ExceptionHandler(StripeException.class)
    @ResponseStatus(BAD_GATEWAY)
    public Map<String,String> providerError() {
        return Map.of("mensaje", "Stripe no pudo completar la operación. Intenta de nuevo más tarde.");
    }
}
