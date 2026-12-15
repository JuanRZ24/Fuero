# Fuero

API para despachos jurídicos. Requiere JDK 21. Los comandos usan PowerShell desde la raíz del repositorio.

## Verificar el arranque sin PostgreSQL

```powershell
Set-Location api/api
.\mvnw.cmd test
```

La primera ejecución puede descargar Maven y dependencias. Las pruebas usan H2 en memoria y puertos locales aleatorios. Para ejecutar solo el registro y el ciclo del expediente por HTTP, usa `.\mvnw.cmd "-Dtest=FlujoLegalHttpTest" test` desde `api/api`.

## Registro y ciclo del expediente

- `POST /api/auth/registro` crea el despacho y su primer administrador en una sola transacción. Requiere `nombreDespacho`, `nombreAbogado`, `email` y `password`. Un registro incompleto devuelve 400 y un duplicado devuelve 409.
- `POST /api/despachos` permite dar de alta un despacho por separado con nombre y RFC opcional. No crea un usuario.
- `POST /api/asuntos` requiere `clienteId`, `tipoAsuntoId` y `etapaProcesalId`. El estado inicial es `ACTIVO`. Los registros antiguos sin estado se muestran como activos.
- `POST /api/movimientos` acepta `asuntoId`, `titulo`, `descripcion`, y opcionalmente `fechaMovimiento` (fecha y hora local ISO) y `fechaVencimiento` (fecha ISO). Devuelve 201. El historial se consulta con `GET /api/movimientos/asunto/{asuntoId}`.
- `PUT /api/asuntos/{id}` acepta cambios parciales. Para cerrar envía `{"estado":"CERRADO"}`. Para reabrir envía `{"estado":"ACTIVO"}`. El cierre conserva los movimientos. Cambiar de etapa requiere que pertenezca al tipo de asunto resultante.
- Los valores de `camposDinamicos` se combinan por clave. Un valor `null` elimina esa clave. Para borrar la descripción envía `{"descripcion":""}`. La API reserva `_fuero_descripcion` dentro del JSONB para guardar la descripción sin modificar el esquema.

## Usar una base PostgreSQL existente

1. Copia `.env.example` a `.env` en la raíz si todavía no existe.
2. Ajusta `DB_URL=jdbc:postgresql://HOST:PUERTO/BASE`, `DB_USERNAME` y `DB_PASSWORD`. La API usa la URL completa. Compose usa `DB_NAME`.
3. Establece `DB_DDL_AUTO=validate` y `DB_SEED_CATALOGOS=false` para validar el esquema sin crear tablas ni insertar catálogos al arrancar.
4. Configura `JWT_SECRET` con un valor aleatorio propio. Para usar archivos configura también las variables de Drive y S3. Mantén el archivo fuera de Git.

```powershell
Set-Location api/api
.\mvnw.cmd spring-boot:run
```

Abre [Swagger UI](http://localhost:8080/swagger-ui/index.html). Si el esquema es incompatible, revisa el error de validación antes de modificar la base.

## Crear una base local de desarrollo

Con Docker Compose, prepara el mismo archivo `.env` con credenciales locales y la URL del ejemplo. Solo para esta base nueva, conserva `DB_DDL_AUTO=update` y `DB_SEED_CATALOGOS=true`. Ejecuta `docker compose up -d postgres-db` desde la raíz y arranca la API como se indica arriba.
