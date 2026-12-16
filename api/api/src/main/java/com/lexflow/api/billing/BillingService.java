package com.lexflow.api.billing;

import com.lexflow.api.model.Asunto;
import com.lexflow.api.model.Despacho;
import com.lexflow.api.repository.AsuntoRepository;
import com.lexflow.api.repository.UsuarioRepository;
import com.lexflow.api.security.TenantContext;
import com.stripe.exception.StripeException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = StripeException.class)
public class BillingService {
    private final BillingConfig config;
    private final StripeGateway stripe;
    private final SubscriptionRepository subscriptions;
    private final UsuarioRepository usuarios;
    private final AsuntoRepository asuntos;
    private final EntityManager em;

    private Subscription locked() {
        Long id = TenantContext.getCurrentTenant();
        lock(id);
        return subscriptions.findById(id).orElseGet(() -> new Subscription(id));
    }

    private void lock(Long id) {
        if (id == null || id <= 0 || em.find(Despacho.class, id, LockModeType.PESSIMISTIC_WRITE) == null)
            throw new ResponseStatusException(FORBIDDEN);
    }

    public void exigirCupoUsuario() {
        if (config.isEnabled() && locked().limite() <= usuarios.countByActivoTrue())
            throw new ResponseStatusException(PAYMENT_REQUIRED, "No quedan asientos disponibles");
    }

    public void exigirPlanDePago() {
        if (config.isEnabled() && "GRATIS".equals(locked().vigente()))
            throw new ResponseStatusException(PAYMENT_REQUIRED, "Requiere plan Solo o superior");
    }

    public void exigirCupoExpediente() {
        if (config.isEnabled() && "GRATIS".equals(locked().vigente())
                && asuntos.countByEstadoNot(Asunto.CERRADO) >= 10)
            throw new ResponseStatusException(PAYMENT_REQUIRED, "El plan Gratis permite 10 expedientes activos");
    }

    public record Summary(boolean disponible, boolean pruebas, String plan, String estado, long usuarios,
            int limite, long expedientes, Instant finPeriodo, boolean cancelaAlFinal, boolean portal,
            boolean contratar, boolean pruebaDisponible, int extras) {}

    Summary summary() throws StripeException {
        var s = locked();
        if (config.ready() && s.clienteStripe != null) sync(s);
        return new Summary(config.ready(), !config.isLive(), s.vigente(), s.estado, usuarios.countByActivoTrue(),
                s.limite(), asuntos.countByEstadoNot(Asunto.CERRADO), s.finPeriodo, s.cancelaAlFinal,
                config.ready() && s.clienteStripe != null, config.ready() && s.suscripcionStripe == null,
                !s.pruebaUsada, s.extras);
    }

    void requestQuote(int seats, String message, String email) {
        if (seats < 15 || message == null || message.length() > 1500) throw new ResponseStatusException(BAD_REQUEST);
        var s = locked();
        s.usuariosFirma = seats;
        s.mensajeFirma = message.strip();
        s.correoFirma = email;
        s.fechaSolicitud = Instant.now();
        subscriptions.save(s);
    }

    Map<String,String> checkout(String plan, int extras, String email) throws StripeException {
        if (!config.ready()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        if (plan == null || !Set.of("SOLO", "DESPACHO").contains(plan) || extras < 0 || extras > 999
                || ("SOLO".equals(plan) && extras > 0)) throw new ResponseStatusException(BAD_REQUEST);
        var s = locked();
        if (usuarios.countByActivoTrue() > ("SOLO".equals(plan) ? 1 : 5 + extras))
            throw new ResponseStatusException(CONFLICT, "Se requieren más asientos");
        if (s.clienteStripe == null) {
            s.clienteStripe = stripe.customer(s.despachoId, email);
            subscriptions.save(s);
        } else {
            sync(s);
            if (s.suscripcionStripe != null) throw new ResponseStatusException(CONFLICT);
        }
        return Map.of("url", stripe.checkout(s, plan, extras));
    }

    Map<String,String> portal() throws StripeException {
        if (!config.ready()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        var s = locked();
        if (s.clienteStripe == null) throw new ResponseStatusException(CONFLICT);
        return Map.of("url", stripe.portal(s.clienteStripe));
    }

    void webhook(String customer) throws StripeException {
        var match = subscriptions.findByClienteStripe(customer);
        if (match.isEmpty()) return;
        var s = match.get();
        lock(s.despachoId);
        em.refresh(s);
        sync(s);
    }

    // El evento solo avisa. Releer Stripe permite repetirlo o recibirlo fuera de orden.
    private void sync(Subscription s) throws StripeException {
        var actual = stripe.current(s);
        if (actual == null) {
            if (s.suscripcionStripe != null) s.estado = "canceled";
            s.suscripcionStripe = null;
            s.plan = "GRATIS";
            s.finPeriodo = null;
            s.cancelaAlFinal = false;
            s.extras = 0;
            return;
        }
        s.suscripcionStripe = actual.id();
        s.plan = actual.plan();
        s.estado = actual.status();
        s.extras = actual.extras();
        s.finPeriodo = actual.end();
        s.cancelaAlFinal = actual.cancel();
        if (!"incomplete".equals(actual.status())) s.pruebaUsada = true;
    }
}
