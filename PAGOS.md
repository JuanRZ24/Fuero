# Fuero · activar suscripciones con Stripe

**Estado inicial** — El código no crea cargos por defecto. La pantalla pública de LexFlow está en `/planes`. Cada administrador gestiona su despacho desde `/suscripcion`. Las credenciales solo se configuran en el backend.

## 1. Preparar el entorno de pruebas

1. Usa una base PostgreSQL separada de producción, con el esquema de Fuero ya creado. Haz un respaldo antes de migrar una base existente.
2. Aplica [001_suscripciones.sql](api/api/migrations/001_suscripciones.sql) y después [002_prueba_unica.sql](api/api/migrations/002_prueba_unica.sql) antes de arrancar la versión nueva, incluso si dejas los cobros apagados. Hibernate valida las tablas al iniciar. Desde la raíz del repo, con la conexión de prueba elegida en el cliente PostgreSQL, ejecuta `psql -v ON_ERROR_STOP=1 -f api/api/migrations/001_suscripciones.sql` y luego `psql -v ON_ERROR_STOP=1 -f api/api/migrations/002_prueba_unica.sql`. Comprueba el destino con `SELECT current_database(), current_schema();` antes de ejecutar cada archivo. La segunda migración crea `pruebas_gratis` y traslada a esa tabla las pruebas que los despachos ya habían consumido.
3. Crea tu cuenta de Stripe y usa un [entorno de pruebas](https://docs.stripe.com/testing). Crea tres productos con precio fijo recurrente en pesos mexicanos, cada mes, por unidad, sin tramos ni transformación de cantidades. Copia **los identificadores de precio** que empiezan por `price_`.

| Producto | Precio mensual MXN | Variable en Fuero |
|---|---:|---|
| Solo | $249 | STRIPE_PRICE_SOLO |
| Despacho | $799 | STRIPE_PRICE_DESPACHO |
| Asiento adicional | $40 | STRIPE_PRICE_EXTRA |

Gratis y Firma no necesitan precio en Stripe. El servidor comprueba moneda, frecuencia y precio de cada concepto antes de abrir Checkout. Si cambias la oferta, actualiza también los importes en StripeGateway y Suscripcion.jsx.

## 2. Configurar Checkout y el portal

En el [portal de clientes](https://docs.stripe.com/customer-management) habilita historial de facturas, actualización del método de pago y cancelación al final del periodo. Deja desactivados los cambios automáticos de producto y cantidad. Los ajustes de asientos y cambios de plan de una suscripción existente se gestionan manualmente en Stripe. Conserva un solo producto base y, para Despacho, una segunda línea opcional de asientos.

Instala la [CLI de Stripe](https://docs.stripe.com/stripe-cli) e inicia sesión en el entorno de prueba. Para desarrollo local deja abierta una terminal con

```sh
stripe login
stripe listen --forward-to http://127.0.0.1:8080/api/suscripcion/webhook
```

En el `.env` de la raíz de Fuero completa las variables de [.env.example](.env.example). El secreto de firma local lo muestra `stripe listen`. No compartas las claves ni las guardes en Git, el navegador o variables `VITE_*`.

```dotenv
BILLING_ENABLED=true
STRIPE_LIVE=false
BILLING_ORIGIN=http://127.0.0.1:5173
STRIPE_SECRET_KEY=sk_test_REEMPLAZAR
STRIPE_WEBHOOK_SECRET=whsec_REEMPLAZAR
STRIPE_PRICE_SOLO=price_REEMPLAZAR_SOLO
STRIPE_PRICE_DESPACHO=price_REEMPLAZAR_DESPACHO
STRIPE_PRICE_EXTRA=price_REEMPLAZAR_EXTRA
```

Usa la dirección exacta que abres en el navegador, sin barra final. Reinicia la API desde `api/api` mediante `.\mvnw.cmd spring-boot:run`. Inicia LexflowFront con `npm ci` y `npm run dev -- --host 127.0.0.1`.

## 3. Verificar antes de vender

- Entra en [Planes](http://127.0.0.1:5173/planes) y registra un despacho de prueba. Gratis incluye un usuario y hasta diez expedientes activos. Cerrar uno libera un lugar. Crear plantillas y movimientos requiere plan de pago.
- En Despacho agrega dos asientos. Verifica siete usuarios y $879 MXN al mes. Completa Checkout con un [método de prueba de Stripe](https://docs.stripe.com/testing#cards). Solo y Despacho ofrecen 30 días de prueba una sola vez por cliente.
- La prueba se aparta al abrir el primer Checkout y queda ligada al correo del administrador que la abre, normalizado en minúsculas, sin la etiqueta posterior a `+` y sin puntos en Gmail. Así `ana@gmail.com`, `a.na@gmail.com` y `ana+despacho2@gmail.com` cuentan como el mismo cliente y registrar un despacho nuevo con cualquiera de ellos ya no concede otros 30 días. Reintentar el Checkout del mismo despacho no gasta la prueba, y un Checkout que ya terminó en Stripe tampoco la devuelve. Consulta lo apartado con `SELECT correo, despacho_id, cliente_stripe, fecha FROM pruebas_gratis ORDER BY fecha DESC;`.
- Límite conocido: un buzón distinto de verdad sí estrena su propia prueba, porque la regla reconoce correos, no personas. Para cerrar ese hueco haría falta comparar la huella de la tarjeta en Stripe al completarse el Checkout, que aún no se implementa.
- Comprueba que el portal abre para el administrador. Revisa en Stripe la entrega de los eventos y comprueba el estado tras cancelar. La URL de retorno por sí sola no concede acceso. La API vuelve a consultar Stripe al recibir avisos y al abrir el resumen.
- Ninguna consulta a Stripe se hace con la fila del despacho bloqueada: la API lee lo necesario, cierra la transacción, llama a Stripe y guarda en una transacción corta que vuelve a leer la fila. Abrir el resumen o el Checkout ya no retrasa las demás operaciones del despacho. Dos peticiones simultáneas comparten la clave de idempotencia del cliente y la del intento de compra, así que no se crean dos clientes ni dos sesiones de Checkout; solo se expiran las sesiones abiertas de un intento anterior con otro plan o número de asientos.
- Prueba con otro despacho. Solo admite un usuario y expedientes ilimitados. Los estados `active` y `trialing` con periodo vigente conceden acceso de pago. Si vence o el pago queda pendiente, los límites vuelven a Gratis. No se borran expedientes ni se desactivan automáticamente usuarios existentes. Se bloquean nuevas altas y reactivaciones que rebasen el cupo.
- Firma guarda la última solicitud de cada despacho desde 15 usuarios. Para atenderla, consulta `SELECT despacho_id, correo_firma, usuarios_firma, mensaje_firma, fecha_solicitud FROM suscripciones WHERE fecha_solicitud IS NOT NULL ORDER BY fecha_solicitud DESC;`. La cotización, el contacto comercial y el alta personalizada son manuales.

## 4. Producción

Usa una base distinta de la de pruebas. Respalda y aplica las dos migraciones en orden. Crea los precios y configura el portal en modo real. Registra el endpoint público HTTPS `/api/suscripcion/webhook` sin modificar el cuerpo de las solicitudes. Selecciona estos [eventos de suscripciones](https://docs.stripe.com/billing/subscriptions/webhooks).

- `checkout.session.completed`
- `customer.subscription.created`, `customer.subscription.updated`, `customer.subscription.deleted`
- `invoice.paid`, `invoice.payment_failed`

Configura el origen HTTPS público, los tres precios reales, la clave de servidor real y el secreto de firma del endpoint de producción. Activa `STRIPE_LIVE=true` y `BILLING_ENABLED=true` solo después de comprobar el entorno de pruebas. Con `BILLING_ENABLED=false` se conservan las funciones anteriores sin límites ni nuevas contrataciones. Apagar el interruptor de Fuero **no cancela cobros ya programados en Stripe**.

Los campos comerciales antiguos de despachos no se importan como suscripciones pagadas. Revisa las cuentas existentes antes de activar cupos. La tabla suscripciones es la fuente de los derechos de cada despacho. Las pruebas automáticas usan H2 y un servidor local que imita las respuestas de Stripe. No sustituyen la validación en la cuenta de Stripe.
