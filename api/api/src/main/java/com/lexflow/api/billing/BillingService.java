package com.lexflow.api.billing;

import com.lexflow.api.model.Asunto;
import com.lexflow.api.model.Despacho;
import com.lexflow.api.repository.AsuntoRepository;
import com.lexflow.api.repository.UsuarioRepository;
import com.lexflow.api.security.TenantContext;
import com.lexflow.api.service.VerificacionCorreoService;
import com.stripe.exception.StripeException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceException;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

/**
 * Ninguna llamada a Stripe ocurre con una transacción abierta: primero se lee lo necesario,
 * después se consulta a Stripe y al final se escribe en una transacción corta que vuelve a leer
 * la fila con bloqueo. Las claves de idempotencia evitan que dos peticiones simultáneas creen
 * dos clientes o dos checkouts.
 */
@Service
@RequiredArgsConstructor
public class BillingService {
    private final BillingConfig config;
    private final StripeGateway stripe;
    private final SubscriptionRepository subscriptions;
    private final PruebaGratisRepository pruebas;
    private final UsuarioRepository usuarios;
    private final AsuntoRepository asuntos;
    private final VerificacionCorreoService verificacion;
    private final EntityManager em;
    private final TransactionTemplate transacciones;

    // --- Acceso a la fila ----------------------------------------------------

    private long despachoActual() {
        Long id = TenantContext.getCurrentTenant();
        if (id == null || id <= 0) throw new ResponseStatusException(FORBIDDEN);
        return id;
    }

    /** Lectura sin bloqueo. La copia se separa para que nadie la modifique fuera de la transacción. */
    private Subscription leer(long despachoId) {
        return transacciones.execute(estado -> {
            if (em.find(Despacho.class, despachoId) == null) throw new ResponseStatusException(FORBIDDEN);
            var fila = subscriptions.findById(despachoId);
            fila.ifPresent(em::detach);
            return fila.orElseGet(() -> new Subscription(despachoId));
        });
    }

    /**
     * Transacción corta y sin llamadas externas: bloquea el despacho, relee la fila y guarda.
     * El bloqueo serializa las peticiones simultáneas del mismo despacho y se libera enseguida.
     */
    private <T> T escribir(long despachoId, Function<Subscription, T> cambio) {
        return transacciones.execute(estado -> {
            if (em.find(Despacho.class, despachoId, LockModeType.PESSIMISTIC_WRITE) == null)
                throw new ResponseStatusException(FORBIDDEN);
            var fila = em.find(Subscription.class, despachoId, LockModeType.PESSIMISTIC_WRITE);
            boolean nueva = fila == null;
            if (nueva) fila = new Subscription(despachoId);
            T resultado = cambio.apply(fila);
            if (nueva) em.persist(fila);
            em.flush();
            em.detach(fila);
            return resultado;
        });
    }

    /** Los límites sí conservan el bloqueo: el alta del despacho termina en la misma transacción. */
    private Subscription bloqueada() {
        long id = despachoActual();
        if (em.find(Despacho.class, id, LockModeType.PESSIMISTIC_WRITE) == null)
            throw new ResponseStatusException(FORBIDDEN);
        return subscriptions.findById(id).orElseGet(() -> new Subscription(id));
    }

    // --- Límites por plan ----------------------------------------------------

    @Transactional
    public void exigirCupoUsuario() {
        if (config.isEnabled() && bloqueada().limite() <= usuarios.countByActivoTrue())
            throw new ResponseStatusException(PAYMENT_REQUIRED, "No quedan asientos disponibles");
    }

    @Transactional
    public void exigirPlanDePago() {
        if (config.isEnabled() && "GRATIS".equals(bloqueada().vigente()))
            throw new ResponseStatusException(PAYMENT_REQUIRED, "Requiere plan Solo o superior");
    }

    @Transactional
    public void exigirCupoExpediente() {
        if (config.isEnabled() && "GRATIS".equals(bloqueada().vigente())
                && asuntos.countByEstadoNot(Asunto.CERRADO) >= 10)
            throw new ResponseStatusException(PAYMENT_REQUIRED, "El plan Gratis permite 10 expedientes activos");
    }

    // --- Suscripción ---------------------------------------------------------

    public record Summary(boolean disponible, boolean pruebas, String plan, String estado, long usuarios,
            int limite, long expedientes, Instant finPeriodo, boolean cancelaAlFinal, boolean portal,
            boolean contratar, boolean pruebaDisponible, int extras) {}

    Summary summary(String email) throws StripeException {
        long id = despachoActual();
        var s = leer(id);
        if (config.ready() && s.clienteStripe != null) s = sincronizar(id, s.clienteStripe);
        return new Summary(config.ready(), !config.isLive(), s.vigente(), s.estado, usuarios.countByActivoTrue(),
                s.limite(), asuntos.countByEstadoNot(Asunto.CERRADO), s.finPeriodo, s.cancelaAlFinal,
                config.ready() && s.clienteStripe != null, config.ready() && s.suscripcionStripe == null,
                pruebaDisponible(s, email), s.extras);
    }

    void requestQuote(int seats, String message, String email) {
        if (seats < 15 || message == null || message.length() > 1500) throw new ResponseStatusException(BAD_REQUEST);
        escribir(despachoActual(), s -> {
            s.usuariosFirma = seats;
            s.mensajeFirma = message.strip();
            s.correoFirma = email;
            s.fechaSolicitud = Instant.now();
            return null;
        });
    }

    Map<String,String> checkout(String plan, int extras, String email) throws StripeException {
        if (!config.ready()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        if (plan == null || !Set.of("SOLO", "DESPACHO").contains(plan) || extras < 0 || extras > 999
                || ("SOLO".equals(plan) && extras > 0)) throw new ResponseStatusException(BAD_REQUEST);
        long id = despachoActual();
        var s = leer(id);
        if (usuarios.countByActivoTrue() > ("SOLO".equals(plan) ? 1 : 5 + extras))
            throw new ResponseStatusException(CONFLICT, "Se requieren más asientos");
        String cliente = s.clienteStripe == null ? registrarCliente(id, email) : s.clienteStripe;
        var actual = sincronizar(id, cliente);
        if (actual.suscripcionStripe != null) throw new ResponseStatusException(CONFLICT);
        boolean prueba = reservarPrueba(id, cliente, email);
        return Map.of("url", stripe.checkout(id, cliente, plan, extras, prueba));
    }

    Map<String,String> portal() throws StripeException {
        if (!config.ready()) throw new ResponseStatusException(SERVICE_UNAVAILABLE);
        var s = leer(despachoActual());
        if (s.clienteStripe == null) throw new ResponseStatusException(CONFLICT);
        return Map.of("url", stripe.portal(s.clienteStripe));
    }

    void webhook(String customer) throws StripeException {
        Long despachoId = transacciones.execute(estado -> subscriptions.findByClienteStripe(customer)
                .map(fila -> { em.detach(fila); return fila.despachoId; }).orElse(null));
        if (despachoId == null) return;
        sincronizar(despachoId, customer);
    }

    // --- Cliente, estado y prueba gratis -------------------------------------

    /**
     * Crea el cliente fuera de toda transacción. La clave de idempotencia devuelve el mismo cliente a
     * dos peticiones simultáneas y al escribir se conserva el que ya estuviera guardado.
     */
    private String registrarCliente(long despachoId, String email) throws StripeException {
        String creado = stripe.customer(despachoId, email);
        return escribir(despachoId, s -> {
            if (s.clienteStripe == null) s.clienteStripe = creado;
            return s.clienteStripe;
        });
    }

    /** Consulta a Stripe sin transacción abierta y guarda el resultado en una transacción corta. */
    private Subscription sincronizar(long despachoId, String cliente) throws StripeException {
        var remoto = stripe.current(cliente);
        return escribir(despachoId, s -> {
            // El evento solo avisa. Releer Stripe permite repetirlo o recibirlo fuera de orden.
            if (!cliente.equals(s.clienteStripe)) return s;
            if (remoto.pruebaUsada()) s.pruebaUsada = true;
            var actual = remoto.activa();
            if (actual == null) {
                if (s.suscripcionStripe != null) s.estado = "canceled";
                s.suscripcionStripe = null;
                s.plan = "GRATIS";
                s.finPeriodo = null;
                s.cancelaAlFinal = false;
                s.extras = 0;
                return s;
            }
            s.suscripcionStripe = actual.id();
            s.plan = actual.plan();
            s.estado = actual.status();
            s.extras = actual.extras();
            s.finPeriodo = actual.end();
            s.cancelaAlFinal = actual.cancel();
            return s;
        });
    }

    /**
     * Una sola prueba de 30 días por correo, aunque se registren despachos nuevos, y solo para
     * correos confirmados: sin esa comprobación bastaba inventar direcciones para encadenar pruebas.
     */
    private boolean pruebaDisponible(Subscription s, String email) {
        if (s.pruebaUsada) return false;
        if (pruebas.findByDespachoId(s.despachoId).isPresent()) return true;
        if (!verificacion.verificado(email)) return false;
        return !pruebas.existsByCorreo(PruebaGratis.normalizar(email));
    }

    /** Aparta la prueba antes de abrir el checkout. Reintentar con el mismo despacho no la gasta. */
    private boolean reservarPrueba(long despachoId, String cliente, String email) {
        try {
            return Boolean.TRUE.equals(escribir(despachoId, s -> {
                if (!pruebaDisponible(s, email)) return false;
                if (pruebas.findByDespachoId(despachoId).isEmpty())
                    pruebas.save(new PruebaGratis(PruebaGratis.normalizar(email), despachoId, cliente));
                return true;
            }));
        } catch (DataIntegrityViolationException | PersistenceException e) {
            // Otro despacho apartó el mismo buzón a la vez: la restricción única decide y
            // este checkout sigue adelante sin prueba, en vez de responder 500.
            return false;
        }
    }
}
