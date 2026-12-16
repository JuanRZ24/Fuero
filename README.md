# Fuero

API para despachos jurídicos. Requiere JDK 21. Los comandos usan PowerShell desde la raíz del repositorio.

## Pagos y suscripciones

Antes de arrancar esta versión sobre PostgreSQL existente, aplica la [migración de suscripciones](api/api/migrations/001_suscripciones.sql). Los cobros y límites comerciales vienen desactivados. Consulta la [guía de Stripe y pruebas](PAGOS.md).

## Verificar el arranque sin PostgreSQL

```powershell
Set-Location api/api
.\mvnw.cmd test
```

La primera ejecución puede descargar Maven y dependencias. Las pruebas usan H2 en memoria y puertos locales aleatorios. Para ejecutar solo el registro y el ciclo del expediente por HTTP, usa `.\mvnw.cmd "-Dtest=FlujoLegalHttpTest" test` desde `api/api`.

## Registro y ciclo del expediente

- `POST /api/auth/registro` crea el despacho y su primer administrador en una sola transacción. Requiere `nombreDespacho`, `nombreAbogado`, `email` y `password`. Un registro incompleto devuelve 400, un correo con formato inválido o una contraseña de menos de 10 caracteres devuelven 400, un duplicado devuelve 409 y demasiados registros desde la misma IP devuelven 429. El alta manda un enlace de confirmación del correo; sin confirmarlo no hay prueba gratis (ver [PAGOS.md](PAGOS.md)).
- `POST /api/auth/verificar` con `{"token":"..."}` —o `GET /api/auth/verificar?token=...`— confirma el correo. `POST /api/auth/verificacion` con `{"email":"..."}` reenvía el enlace y responde 204 siempre.
- El alta de despachos es solo la del registro. `GET /api/despachos` devuelve únicamente el despacho del token y `GET /api/despachos/{id}` responde 403 para cualquier otro.
- El alta, la edición y la baja de usuarios (`POST`, `PUT` y `DELETE /api/usuarios/**`) son del rol `ADMINISTRADOR`. Las respuestas de usuario no incluyen `passwordHash` ni `googleRefreshToken`.
- `POST /api/asuntos` requiere `clienteId`, `tipoAsuntoId` y `etapaProcesalId`. El estado inicial es `ACTIVO`. Los registros antiguos sin estado se muestran como activos.
- `POST /api/movimientos` acepta `asuntoId`, `titulo`, `descripcion`, y opcionalmente `fechaMovimiento` (fecha y hora local ISO) y `fechaVencimiento` (fecha ISO). Devuelve 201. El historial se consulta con `GET /api/movimientos/asunto/{asuntoId}`.
- `PUT /api/asuntos/{id}` acepta cambios parciales. Para cerrar envía `{"estado":"CERRADO"}`. Para reabrir envía `{"estado":"ACTIVO"}`. El cierre conserva los movimientos. Cambiar de etapa requiere que pertenezca al tipo de asunto resultante.
- Los valores de `camposDinamicos` se combinan por clave. Un valor `null` elimina esa clave. Para borrar la descripción envía `{"descripcion":""}`. La API reserva `_fuero_descripcion` dentro del JSONB para guardar la descripción sin modificar el esquema.

## Kanban, clientes y plantillas

- Para mover una tarjeta, usa `PUT /api/tareas/{id}/estado` con `{"estado":"EN_PROGRESO"}`. Admite `PENDIENTE`, `EN_PROGRESO` y `COMPLETADA`. Se puede volver a cualquier columna. Devuelve 204, 400 para estados inválidos y 404 si la tarea no existe. Consulta el tablero con `GET /api/tareas`.
- `PUT /api/clientes/{id}` actualiza nombre, email y teléfono. Ejemplo de cambio parcial en el cuerpo de la petición `{"email":"contacto@example.test","telefono":"456"}`. Los campos omitidos o nulos se conservan. Usa una cadena vacía para borrar el teléfono. Nombre o correo en blanco devuelven 400. Un correo duplicado devuelve 409 y se revierte la edición completa.
- `GET /api/plantillas/{id}` incluye el booleano `requerido` de cada campo. El listado general sigue mostrando un resumen.

## Revisión documental

1. Sube el documento por `POST /api/documentos` con los campos multipart `archivo`, `asuntoId`, `etapaId` y, opcionalmente, `descripcion`. El historial arranca en `PENDIENTE`.
2. Envía `{"estado":"EN_REVISION","observaciones":"Listo para revisar"}` a `PUT /api/documentos/{id}/estado`. Las observaciones son opcionales.
3. Un coordinador o administrador decide entre `APROBADO`, `RECHAZADO` y `CORRECCION`. Desde rechazo se puede volver a corrección. La aprobación es final. Repetir el estado no agrega otro evento. Una transición inválida devuelve 409.
4. En corrección, usa `POST /api/documentos/{id}/correccion` con `archivo` y, opcionalmente, `observaciones` en multipart. La nueva versión pasa a revisión. Para reenviar sin cambiar el archivo usa el cambio de estado.
5. Consulta `GET /api/documentos/{id}/historial`. Para descargar una versión, solicita `GET /api/documentos/{id}/historial/{evento}/descargar` con el ID del evento. La ruta `GET /api/documentos/{id}/descargar` apunta a la versión actual.

Cerrar el asunto conserva sus versiones. Eliminarlo solicita el borrado de los archivos después de confirmar la transacción. Los documentos anteriores a esta función no reciben eventos retroactivos.

### Prueba opcional con MinIO local

Con el ejecutable de MinIO disponible, desde `api/api` en PowerShell:

```powershell
$env:FUERO_MINIO_BIN = (Resolve-Path .\target\minio.exe).Path
.\mvnw.cmd "-Dtest=MinioLocalIT" test
```

Ajusta la ruta si el ejecutable está en otra carpeta. La prueba crea un servidor temporal de uso local, comprueba el contenido de dos archivos con el mismo nombre y detiene el proceso. La suite normal usa almacenamiento simulado.

## Usar una base PostgreSQL existente

1. Copia `.env.example` a `.env` en la raíz si todavía no existe.
2. Ajusta `DB_URL=jdbc:postgresql://HOST:PUERTO/BASE`, `DB_USERNAME` y `DB_PASSWORD`. La API usa la URL completa. Compose usa `DB_NAME`.
3. Establece `DB_DDL_AUTO=validate` y `DB_SEED_CATALOGOS=false` para validar el esquema sin crear tablas ni insertar catálogos al arrancar.
4. Configura `JWT_SECRET` con un valor aleatorio propio. Para usar archivos configura también las variables de Drive y S3. Mantén el archivo fuera de Git.

```powershell
Set-Location api/api
.\mvnw.cmd spring-boot:run
```

La documentación viene apagada. Para abrir [Swagger UI](http://localhost:8080/swagger-ui/index.html) en desarrollo, arranca con `SPRINGDOC_ENABLED=true` en el `.env`; aun así exige un token de acceso, así que autentícate con el botón **Authorize**. Si el esquema es incompatible, revisa el error de validación antes de modificar la base.

## Crear una base local de desarrollo

Con Docker Compose, prepara el mismo archivo `.env` con credenciales locales y la URL del ejemplo. Solo para esta base nueva, conserva `DB_DDL_AUTO=update` y `DB_SEED_CATALOGOS=true`. Ejecuta `docker compose up -d postgres-db` desde la raíz y arranca la API como se indica arriba.
