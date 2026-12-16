package com.lexflow.api.billing;

import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.net.RequestOptions;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.SubscriptionListParams;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionListParams;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
@RequiredArgsConstructor
class StripeGateway {
    static final String INTENTO = "fuero_intento";
    private final BillingConfig config;

    StripeClient client() {
        return StripeClient.builder().setApiKey(config.getKey()).setConnectTimeout(4000)
                .setReadTimeout(8000).setMaxNetworkRetries(0).build();
    }

    // La clave depende solo del despacho: dos peticiones simultáneas reciben el mismo cliente.
    String customer(long id, String email) throws StripeException {
        var params = CustomerCreateParams.builder().setEmail(email)
                .putMetadata("despacho", Long.toString(id)).build();
        return client().v1().customers().create(params, RequestOptions.builder()
                .setIdempotencyKey("fuero-customer-" + config.getOrigin() + "-" + id).build()).getId();
    }

    private SessionCreateParams.LineItem item(String price, long amount, long quantity) throws StripeException {
        var p = client().v1().prices().retrieve(price);
        if (!Boolean.TRUE.equals(p.getActive()) || !"mxn".equals(p.getCurrency())
                || !Long.valueOf(amount).equals(p.getUnitAmount()) || p.getRecurring() == null
                || !"month".equals(p.getRecurring().getInterval()) || p.getRecurring().getIntervalCount() != 1
                || !"licensed".equals(p.getRecurring().getUsageType()) || p.getTransformQuantity() != null)
            throw new ResponseStatusException(CONFLICT, "Precio de Stripe incompatible");
        return SessionCreateParams.LineItem.builder().setPrice(price).setQuantity(quantity).build();
    }

    // Identifica el intento de compra. No cambia entre reintentos con los mismos datos.
    static String intento(long despachoId, String plan, int extras, boolean prueba) {
        return "fuero-checkout-" + despachoId + "-" + plan + "-" + extras + (prueba ? "-prueba" : "");
    }

    String checkout(long despachoId, String customer, String plan, int extras, boolean prueba)
            throws StripeException {
        String intento = intento(despachoId, plan, extras, prueba);
        var sessions = client().v1().checkout().sessions();
        var params = SessionCreateParams.builder().setCustomer(customer)
                .setMode(SessionCreateParams.Mode.SUBSCRIPTION)
                .setSuccessUrl(config.getOrigin() + "/suscripcion?resultado=exito")
                .setCancelUrl(config.getOrigin() + "/suscripcion?resultado=cancelado")
                .setClientReferenceId(Long.toString(despachoId))
                .putMetadata(INTENTO, intento)
                .addLineItem("SOLO".equals(plan) ? item(config.getSolo(), 24900, 1)
                                                 : item(config.getDespacho(), 79900, 1));
        if (extras > 0) params.addLineItem(item(config.getExtra(), 4000, extras));
        // Solo se expiran las sesiones de otro intento. La del intento en curso se conserva porque
        // la clave de idempotencia devuelve esa misma sesión y evita abrir dos checkouts a la vez.
        var open = sessions.list(SessionListParams.builder().setCustomer(customer)
                .setStatus(SessionListParams.Status.OPEN).build());
        for (var previous : open.getData()) {
            Map<String,String> etiquetas = previous.getMetadata();
            if (Long.toString(despachoId).equals(previous.getClientReferenceId())
                    && !intento.equals(etiquetas == null ? null : etiquetas.get(INTENTO)))
                sessions.expire(previous.getId());
        }
        // Volver a consultar después de expirar la sesión anterior evita duplicar una compra ya finalizada.
        if (current(customer).activa() != null) throw new ResponseStatusException(CONFLICT);
        if (prueba) params.setSubscriptionData(SessionCreateParams.SubscriptionData.builder()
                .setTrialPeriodDays(30L).build());
        return sessions.create(params.build(), RequestOptions.builder()
                .setIdempotencyKey(intento).build()).getUrl();
    }

    String portal(String customer) throws StripeException {
        var params = com.stripe.param.billingportal.SessionCreateParams.builder()
                .setCustomer(customer).setReturnUrl(config.getOrigin() + "/suscripcion").build();
        return client().v1().billingPortal().sessions().create(params).getUrl();
    }

    record State(String id, String status, String plan, int extras, Instant end, boolean cancel) {}

    /** Lo que Stripe sabe del cliente. pruebaUsada queda en firme aunque la suscripción ya no exista. */
    record Remote(State activa, boolean pruebaUsada) {}

    Remote current(String customer) throws StripeException {
        boolean pruebaUsada = false;
        var subscriptions = client().v1().subscriptions().list(SubscriptionListParams.builder()
                .setCustomer(customer).setStatus(SubscriptionListParams.Status.ALL).setLimit(100L).build());
        for (var sub : subscriptions.autoPagingIterable()) {
            if ("canceled".equals(sub.getStatus())) pruebaUsada = true;
            if (Set.of("canceled", "incomplete_expired").contains(sub.getStatus())) continue;
            String plan = null;
            int extras = 0;
            Instant end = null;
            for (var line : sub.getItems().getData()) {
                String price = line.getPrice().getId();
                if (price.equals(config.getExtra())) extras += Math.toIntExact(line.getQuantity());
                if (price.equals(config.getSolo()) || price.equals(config.getDespacho())) {
                    plan = price.equals(config.getSolo()) ? "SOLO" : "DESPACHO";
                    end = Instant.ofEpochSecond(line.getCurrentPeriodEnd());
                }
            }
            if (plan != null) return new Remote(new State(sub.getId(), sub.getStatus(), plan,
                    plan.equals("DESPACHO") ? extras : 0, end,
                    Boolean.TRUE.equals(sub.getCancelAtPeriodEnd()) || sub.getCancelAt() != null),
                    pruebaUsada || !"incomplete".equals(sub.getStatus()));
        }
        return new Remote(null, pruebaUsada);
    }
}
