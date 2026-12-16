package com.lexflow.api.billing;

import com.stripe.StripeClient;
import com.stripe.exception.StripeException;
import com.stripe.net.RequestOptions;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.SubscriptionListParams;
import com.stripe.param.checkout.SessionCreateParams;
import com.stripe.param.checkout.SessionListParams;
import java.time.Instant;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
@RequiredArgsConstructor
class StripeGateway {
    private final BillingConfig config;

    StripeClient client() {
        return StripeClient.builder().setApiKey(config.getKey()).setConnectTimeout(4000)
                .setReadTimeout(8000).setMaxNetworkRetries(0).build();
    }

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

    String checkout(Subscription s, String plan, int extras) throws StripeException {
        var sessions = client().v1().checkout().sessions();
        var params = SessionCreateParams.builder().setCustomer(s.clienteStripe)
                .setMode(SessionCreateParams.Mode.SUBSCRIPTION)
                .setSuccessUrl(config.getOrigin() + "/suscripcion?resultado=exito")
                .setCancelUrl(config.getOrigin() + "/suscripcion?resultado=cancelado")
                .setClientReferenceId(s.despachoId.toString())
                .addLineItem("SOLO".equals(plan) ? item(config.getSolo(), 24900, 1)
                                                 : item(config.getDespacho(), 79900, 1));
        if (extras > 0) params.addLineItem(item(config.getExtra(), 4000, extras));
        var open = sessions.list(SessionListParams.builder().setCustomer(s.clienteStripe)
                .setStatus(SessionListParams.Status.OPEN).build());
        for (var previous : open.getData()) {
            if (s.despachoId.toString().equals(previous.getClientReferenceId())) sessions.expire(previous.getId());
        }
        // Volver a consultar después de expirar la sesión anterior evita duplicar una compra ya finalizada.
        if (current(s) != null) throw new ResponseStatusException(CONFLICT);
        if (!s.pruebaUsada) params.setSubscriptionData(SessionCreateParams.SubscriptionData.builder()
                .setTrialPeriodDays(30L).build());
        return sessions.create(params.build()).getUrl();
    }

    String portal(String customer) throws StripeException {
        var params = com.stripe.param.billingportal.SessionCreateParams.builder()
                .setCustomer(customer).setReturnUrl(config.getOrigin() + "/suscripcion").build();
        return client().v1().billingPortal().sessions().create(params).getUrl();
    }

    record State(String id, String status, String plan, int extras, Instant end, boolean cancel) {}

    State current(Subscription local) throws StripeException {
        var subscriptions = client().v1().subscriptions().list(SubscriptionListParams.builder()
                .setCustomer(local.clienteStripe).setStatus(SubscriptionListParams.Status.ALL).setLimit(100L).build());
        for (var sub : subscriptions.autoPagingIterable()) {
            if ("canceled".equals(sub.getStatus())) local.pruebaUsada = true;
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
            if (plan != null) return new State(sub.getId(), sub.getStatus(), plan,
                    plan.equals("DESPACHO") ? extras : 0, end,
                    Boolean.TRUE.equals(sub.getCancelAtPeriodEnd()) || sub.getCancelAt() != null);
        }
        return null;
    }
}
