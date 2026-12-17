# Fuero · activar suscripciones con Stripe

**Estado inicial** — El código no crea cargos por defecto. La pantalla pública de LexFlow está en `/planes`. Cada administrador gestiona su despacho desde `/suscripcion`. Las credenciales solo se configuran en el backend.

## 1. Preparar el entorno de pruebas

1. Usa una base PostgreSQL separada de producción, con el esquema de Fuero ya creado. Haz un respaldo antes de migrar una base existente.
2. Aplica **en orden** las cuatro migraciones antes de arrancar la versión nueva, incluso si dejas los cobros apagados. Hibernate valida las tablas al iniciar. Desde la raíz del repo, con la conexión de prueba elegida en el cliente PostgreSQL:

```sh
psql -v ON_ERROR_STOP=1 -f api/api/migrations/001_suscripciones.sql
psql -v ON_ERROR_STOP=1 -f api/api/migrations/002_prueba_unica.sql
psql -v ON_ERROR_STOP=1 -f api/api/migrations/003_verificacion_correo.sql
psql -v ON_ERROR_STOP=1 -f api/api/migrations/004_prueba_unica_por_correo.sql
```

   Comprueba el destino con `SELECT current_database(), current_schema();` antes de ejecutar cada archivo. La `002` crea `pruebas_gratis` y traslada a esa tabla las pruebas que los despachos ya habían consumido. La `003` añade a `usuarios` la confirmación del correo (`correo_verificado`, `token_verificacion`, `token_verificacion_expira`). La `004` canonicaliza `googlemail.com` a `gmail.com`, borra las reservas duplicadas que queden (conserva la más antigua de cada buzón) y añade `UNIQUE (correo)` a `pruebas_gratis`.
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

Configura también el correo de confirmación y, si lo necesitas, los límites de intentos y los orígenes de CORS. Todo está en [.env.example](.env.example):

```dotenv
CORS_ORIGINS=http://127.0.0.1:5173
SPRINGDOC_ENABLED=false
CORREO_EMISOR=bitacora
CORREO_ENLACE_BASE=http://127.0.0.1:5173
```

Usa la dirección exacta que abres en el navegador, sin barra final. Reinicia la API desde `api/api` mediante `.\mvnw.cmd spring-boot:run`. Inicia LexflowFront con `npm ci` y `npm run dev -- --host 127.0.0.1`.

## 3. Verificar antes de vender

- Entra en [Planes](http://127.0.0.1:5173/planes) y registra un despacho de prueba. Gratis incluye un usuario y hasta diez expedientes activos. Cerrar uno libera un lugar. Crear plantillas y movimientos requiere plan de pago.
- En Despacho agrega dos asientos. Verifica siete usuarios y $879 MXN al mes. Completa Checkout con un [método de prueba de Stripe](https://docs.stripe.com/testing#cards). Solo y Despacho ofrecen 30 días de prueba una sola vez por cliente.
- **La prueba exige el correo confirmado.** Al registrarse, la API manda un enlace de un solo uso que caduca a las 48 horas; `pruebaDisponible` es falso hasta que se usa. Quien no lo reciba puede pedir otro con `POST /api/auth/verificacion` con `{"email":"..."}` (responde 204 siempre, para no delatar qué correos existen). El enlace se confirma con `POST /api/auth/verificar` con `{"token":"..."}` o abriendo `GET /api/auth/verificar?token=...`. De la base solo se guarda la huella SHA-256 del enlace.
- La prueba se aparta al abrir el primer Checkout y queda ligada al correo del administrador que la abre, normalizado en minúsculas, con `googlemail.com` tratado como `gmail.com`, sin la etiqueta posterior a `+` en los proveedores que la ignoran y sin puntos en Gmail. Así `ana@gmail.com`, `a.na@gmail.com`, `ana+despacho2@gmail.com` y `ana@googlemail.com` cuentan como el mismo cliente. Reintentar el Checkout del mismo despacho no gasta la prueba, y un Checkout que ya terminó en Stripe tampoco la devuelve. `pruebas_gratis.correo` tiene restricción `UNIQUE`, así que dos despachos que abren Checkout a la vez con el mismo buzón ya no consiguen 60 días: el segundo sigue sin prueba en vez de fallar. Consulta lo apartado con `SELECT correo, despacho_id, cliente_stripe, fecha FROM pruebas_gratis ORDER BY fecha DESC;`.
- Límite conocido: un buzón distinto de verdad, confirmado, sí estrena su propia prueba, porque la regla reconoce correos, no personas. Para cerrar ese hueco haría falta comparar la huella de la tarjeta en Stripe al completarse el Checkout, que aún no se implementa.
- Las cuentas creadas antes de la migración `003` quedan **sin confirmar** a propósito: darlas por buenas conservaría la vía de pruebas encadenadas. No pierden la suscripción ni la prueba que ya estén usando; solo necesitan confirmar el correo para estrenar una nueva.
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

Aplica las cuatro migraciones en orden también aquí. Configura un emisor de correo real (`CORREO_EMISOR=smtp`): con el valor por defecto `bitacora` el enlace de confirmación **solo se escribe en el registro de la aplicación**, así que nadie puede confirmar su correo y nadie estrena la prueba gratis.

Los campos comerciales antiguos de despachos no se importan como suscripciones pagadas. Revisa las cuentas existentes antes de activar cupos. La tabla suscripciones es la fuente de los derechos de cada despacho. Las pruebas automáticas usan H2 y un servidor local que imita las respuestas de Stripe. No sustituyen la validación en la cuenta de Stripe.


## 5. Correo de confirmación

La prueba gratis depende de que el buzón sea real, así que el registro manda un enlace de confirmación. La salida de correo es intercambiable (`EmisorCorreo`) y la elige `fuero.correo.emisor`:

| Valor | Qué hace | Para qué sirve |
|---|---|---|
| `bitacora` (por defecto) | Escribe destino, asunto y enlace en el registro de la aplicación, con nivel WARN. No envía nada. | Desarrollo y pruebas. |
| `smtp` | Envía con las propiedades `spring.mail.*` de Spring Boot. | Producción. |

**Qué falta configurar para producción:** un servidor SMTP (o el relay del proveedor de correo) y un remitente verificado en ese dominio.

```dotenv
CORREO_EMISOR=smtp
CORREO_REMITENTE=no-responder@tu-dominio.mx
CORREO_ENLACE_BASE=https://app.tu-dominio.mx
CORREO_SMTP_HOST=smtp.tu-proveedor.mx
CORREO_SMTP_PUERTO=587
CORREO_SMTP_USUARIO=REEMPLAZAR
CORREO_SMTP_PASSWORD=REEMPLAZAR
CORREO_SMTP_STARTTLS=true
```

`CORREO_ENLACE_BASE` es el origen del frontend, que debe atender `/verificar-correo?token=...` y llamar a `POST /api/auth/verificar`. Mientras esa pantalla no exista, el enlace del correo funciona por sí solo: `GET /api/auth/verificar?token=...` confirma la cuenta y responde el mensaje en JSON. Si `CORREO_ENLACE_BASE` queda vacío, el correo lleva el token suelto en vez de un enlace.

Para otro proveedor (API HTTP de Resend, SES, Mailgun…) basta con una clase nueva que implemente `EmisorCorreo` y se active con su propio valor de `fuero.correo.emisor`; el resto de la aplicación no cambia.

## 6. Cambios de contrato de la API

Esta versión corrige los hallazgos de la auditoría de seguridad y con ello cambian algunas respuestas y permisos. Lo que el frontend debe saber:

| Punto de la API | Antes | Ahora |
|---|---|---|
| `GET /api/usuarios`, `/api/usuarios/{id}`, `/api/usuarios/rol/{rol}` | Devolvían la entidad completa, con `passwordHash`, `password`, `googleRefreshToken`, `authorities`, `username`, `enabled` y demás accesores de UserDetails | Ya no incluyen ninguno de esos campos. Siguen trayendo `id`, `nombre`, `email`, `rol`, `activo` y ahora `correoVerificado`. El alta sigue aceptando `passwordHash` en el cuerpo |
| `POST`, `PUT` y `DELETE /api/usuarios/**` | Cualquier usuario autenticado | Solo `ADMINISTRADOR`. Un administrador no puede cambiar su propio rol, desactivarse ni darse de baja (409) |
| `PUT /api/usuarios/{id}` con `rol` | Aplicaba el rol recibido | Solo un administrador cambia roles, y nunca el suyo |
| `POST /api/usuarios` con `correoVerificado` | — | El campo es de solo lectura: el alta no puede marcar un correo como confirmado |
| `GET /api/despachos` | La lista de todos los despachos de la plataforma | Una lista con un solo elemento: el despacho del token |
| `GET /api/despachos/{id}` | Cualquier despacho | 403 si el id no es el del token. Responde un DTO con `id`, `nombre`, `rfc`, `tipoPlan`, `fechaVencimientoPlan` y `activo`; ya no trae `carpetaDriveId`, `limiteUsuariosGratis` ni `precioUsuarioExtra` |
| `POST /api/despachos` | Creaba un despacho | Retirado. El alta la hace `POST /api/auth/registro` |
| `POST /api/plantillas` | Cualquier autenticado (las anotaciones no se aplicaban) | `ADMINISTRADOR` o `COORDINADOR` |
| `GET /api/plantillas`, `/api/plantillas/{id}` | Cualquier autenticado | `ADMINISTRADOR`, `COORDINADOR` o `PROYECTISTA` |
| `POST /api/auth/registro` | Aceptaba cualquier cadena como correo y contraseñas de un carácter | Valida el formato del correo y exige al menos 10 caracteres de contraseña, sin contraseñas comunes (400). Límite de 20 registros por IP cada 15 minutos (429). La respuesta trae `correoVerificado: false` |
| `POST /api/auth/login` | Intentos ilimitados; las cuentas desactivadas entraban | Límite de 10 intentos fallidos por IP y por correo cada 15 minutos (429). Una cuenta desactivada recibe el mismo «Credenciales incorrectas» de siempre. La respuesta trae `correoVerificado` |
| Peticiones con token caducado o inválido | 403 genérico | 401 con el motivo (`El token de acceso ha expirado.` / `El token de acceso es inválido.`). Un token de una cuenta desactivada o borrada responde 401 `La cuenta ya no tiene acceso.` |
| `GET /api/suscripcion` → `pruebaDisponible` | Verdadero con solo registrarse | Falso hasta confirmar el correo |
| `POST /api/auth/verificar`, `GET /api/auth/verificar`, `POST /api/auth/verificacion` | — | Nuevos, públicos |
| `/swagger-ui/**`, `/v3/api-docs/**` | Públicos | Exigen autenticación y además están apagados salvo con `SPRINGDOC_ENABLED=true` |

Los orígenes de CORS ya no están fijos en el código: se configuran con `CORS_ORIGINS` (lista separada por comas) y la aplicación no arranca si alguno lleva comodín, porque las peticiones viajan con credenciales.

## 7. Pendiente de la auditoría

- **Rotar las credenciales que quedaron en el historial de Git** (`DB_PASSWORD`, las tres de Google Drive y las dos del almacenamiento de objetos) y, después, decidir si se reescribe el historial. Aquí no se ha tocado el historial ni se ha borrado ningún commit: `.env` sigue ignorado y fuera de HEAD, y [.env.example](.env.example) solo lleva marcadores.
- Comparar la huella del método de pago en Stripe al completarse el Checkout, para que un buzón real distinto no estrene otra prueba.
- El límite de intentos vive en memoria: con varias instancias detrás de un balanceador cuenta por instancia. La IP se lee de la conexión, no de `X-Forwarded-For`; detrás de un proxy hay que configurar las cabeceras de reenvío (`server.forward-headers-strategy`) para que el límite distinga clientes.
