# Fuero · Estado después de P3

**14 de 14 recorridos funcionales probados en local.** Queda pendiente validar la instalación del servidor con PostgreSQL y MinIO juntos. Esta cifra describe los recorridos de la API y no mide la preparación para producción.

## Documentos

- [Prueba HTTP](api/api/src/test/java/com/lexflow/api/RevisionDocumentoHttpTest.java) con H2 y almacenamiento simulado. Verifica la carga inicial, rechazo de aprobación anticipada, revisión, rechazo, corrección con otro archivo y aprobación. Comprueba el historial cronológico, las notas, el autor, el enlace de la versión original y la eliminación de ambas versiones al borrar el asunto de prueba.
- [Prueba de almacenamiento](api/api/src/test/java/com/lexflow/api/MinioLocalIT.java) con un proceso real de MinIO en la computadora local. Comprueba dos archivos con el mismo nombre, el contenido descargado por URL temporal y la eliminación en el bucket de prueba.
- El administrador y el coordinador pueden decidir una revisión. Se eligió la aprobación como estado final. Los documentos existentes no reciben un historial inventado de eventos pasados.

Los pasos para repetir las pruebas se encuentran en el [README](README.md). Las mediciones que siguen corresponden a fases anteriores.

---

## Histórico de P2

**13 de 14 flujos completos en el alcance probado del backend.** Queda parcial el flujo documental, que requiere comprobar MinIO real e implementar revisión e historial.

| Flujo | Comprobación por HTTP |
|---|---|
| Kanban | La tarea pasó de pendiente a en progreso y completada. Repetir el cierre y reabrirla conservó el responsable. El listado y el detalle reflejaron cada cambio. |
| Clientes | Al actualizar teléfono y correo se conservó el nombre. Un correo duplicado devolvió 409 y se revirtió toda la edición. Nombre y correo en blanco devolvieron 400. |
| Plantillas | El detalle devolvió el campo obligatorio como verdadero y el opcional como falso, incluso tras recargar desde la base. |

Las pruebas de P2 están en [FlujoLegalHttpTest](api/api/src/test/java/com/lexflow/api/FlujoLegalHttpTest.java) y [DocumentosTest](api/api/src/test/java/com/lexflow/api/DocumentosTest.java). Se usó H2 en memoria. El tablero admite transiciones entre las tres columnas. No se probó una interfaz gráfica.

---

## Histórico de P0 y P1

**10 de 14 flujos completos en el alcance probado. Quedan 4 parciales y 0 bloqueados.**

| Indicador | Antes | Después |
|---|---:|---:|
| Completos | 6 | 10 |
| Parciales | 6 | 4 |
| Bloqueados | 2 | 0 |
| Peticiones con error en el recorrido de 58 solicitudes | 3 | 0 |

## Cambios verificados

| Flujo | Evidencia después del cambio |
|---|---|
| Registro | HTTP 200. Se pudo iniciar sesión y crear un cliente con la cuenta nueva. El intento duplicado devolvió 409 y se revirtió la creación del despacho. |
| Alta directa de despachos | HTTP 201. La consulta del ID creado devolvió el nombre enviado. |
| Movimientos | HTTP 201. El historial recuperó el título, el autor y las fechas. Se probaron la fecha automática y la indicada por el usuario. |
| Expedientes | El alta conservó descripción y estado ACTIVO. Se guardaron la etapa 2 y el monto 20. Cierre y reapertura conservaron el historial. |

Siguen completos el ingreso, usuarios, tipos de asunto, consulta de etapas, asignación de participantes y vencimientos. Los cuatro parciales son clientes, tareas, plantillas y documentos. La API aún permite registrar movimientos después del cierre. El cierre solo cambia el estado, sin bloquear ediciones ni cancelar plazos.

## Alcance y próximos pasos

Pasaron 23 pruebas Maven, incluidas dos pruebas de integración HTTP en [FlujoLegalHttpTest](api/api/src/test/java/com/lexflow/api/FlujoLegalHttpTest.java). Una de ellas recorre el registro, primer ingreso, cliente, expediente, movimiento, cambio de etapa, cierre y reapertura desde cero. La corrida adicional de 46 operaciones usa otro usuario ficticio para comparar los resultados con la evaluación inicial. Se emplearon H2 y S3 simulado. No se realizaron escrituras en el servidor real ni se desplegaron los cambios.

Antes de usar datos reales, verificar en una copia de PostgreSQL la inserción del administrador y la compatibilidad con la clave JSONB reservada `_fuero_descripcion`. Una clave histórica con ese mismo nombre se interpretaría como descripción. Véase el [contrato de la API](README.md).

<details>
<summary>Resultados de las 58 peticiones tras P0 y P1</summary>

```text
FLOW POST auth/registro 200
FLOW POST auth/login 200
FLOW GET despachos 200 count=2
FLOW GET despachos/2 200 2
FLOW POST despachos 201 3
FLOW GET usuarios 200 count=1
FLOW POST usuarios 201 3
FLOW GET usuarios/3 200 3
FLOW GET usuarios/rol/PROYECTISTA 200 count=1
FLOW PUT usuarios/3 200 3
FLOW GET usuarios/3 200 3
CHECK usuario /nombre="Lucas"
CHECK usuario /rol="COORDINADOR"
CHECK usuario /activo=false
FLOW DELETE usuarios/3 204
FLOW GET usuarios 200 count=1
FLOW GET tipo-asunto 200 count=1
FLOW GET etapas 200 count=6
FLOW GET etapas/tipo-asunto/1 200 count=6
FLOW POST tipo-asunto 201 2
FLOW PUT tipo-asunto/2 200 2
FLOW GET tipo-asunto/2 200 2
CHECK tipo /nombre="Laboral"
FLOW DELETE tipo-asunto/2 204
FLOW GET tipo-asunto 200 count=1
FLOW POST clientes 201 1
FLOW GET clientes 200 count=1
FLOW PUT clientes/1 200 1
FLOW GET clientes/1 200 1
CHECK cliente /nombre="Nuevo"
CHECK cliente /telefono="123"
CHECK cliente /email="uno@example.invalid"
FLOW POST clientes 201 2
FLOW DELETE clientes/2 204
FLOW GET clientes 200 count=1
FLOW POST plantillas 200 1
FLOW GET plantillas 200 count=1
FLOW GET plantillas/1 200 1
CHECK plantilla /campos/0/requerido=false
CHECK plantilla /campos/0/nombreKey="monto"
FLOW GET documentos 200 count=0
FLOW POST asuntos 200 1
FLOW GET asuntos 200 count=1
FLOW GET asuntos/1 200 1
CHECK alta /estado="ACTIVO"
CHECK alta /descripcion="Texto"
CHECK alta /camposDinamicos={"monto":10}
CHECK alta /etapaActual/nombre="Demanda"
FLOW PUT asuntos/1 200 1
FLOW GET asuntos/1 200 1
CHECK editar /actoImpugnar="Editado"
CHECK editar /estado="CERRADO"
CHECK editar /etapaProcesalId=2
CHECK editar /camposDinamicos={"monto":20}
FLOW POST asuntos/1/participantes/2 200
FLOW POST asuntos/1/participantes/2 200
FLOW GET asuntos/1/participantes 200 count=1
FLOW POST movimientos 201
FLOW GET movimientos/asunto/1 200 count=1
CHECK mov /0/titulo="Demanda"
CHECK mov /0/fechaMovimiento="2026-12-14T23:37:52.054313"
CHECK mov /0/fechaVencimiento="2031-01-03"
FLOW POST vencimientos 200 1
FLOW GET vencimientos/pendientes 200 count=1
FLOW GET vencimientos/asunto/1 200 count=1
FLOW PUT vencimientos/1/completar 200
FLOW GET vencimientos/pendientes 200 count=0
FLOW GET vencimientos/asunto/1 200 count=1
CHECK fin /0/completado=true
FLOW POST tareas 201 1
FLOW GET tareas 200 count=1
FLOW GET tareas/1 200 1
CHECK tarea /titulo="Revisar"
CHECK tarea /estado="PENDIENTE"
CHECK tarea /usuarioAsignado/nombre="Ana"
FLOW POST documentos 201
FLOW GET documentos 200 count=1
FLOW GET documentos/1 200 1
CHECK detalle /nombre="demo.txt"
CHECK detalle /estadoRevision="PENDIENTE"
FLOW GET documentos/1/descargar 200
CHECK contenido=true
FLOW POST asuntos 200 2
FLOW DELETE asuntos/2 204
FLOW GET asuntos 200 count=1
```
</details>

---

## Diagnóstico anterior a P0 y P1

**6 flujos completos en el alcance probado, 6 parciales y 2 bloqueados.** Si un despacho nuevo intenta empezar desde cero, se detiene en el registro. Un despacho ya creado puede trabajar con expedientes y vencimientos, pero no registrar movimientos por HTTP ni cerrar asuntos.

## Qué se probó

Se agruparon las 46 operaciones de 12 controladores en 14 objetivos de usuario. Se ejecutaron 58 peticiones a un servidor local con H2 en modo PostgreSQL. Tres devolvieron errores. Se usaron datos ficticios y un simulador local de S3. Tras fallar el registro, se prepararon un despacho y una cuenta de prueba directamente en H2 para comprobar el resto. No se hicieron escrituras en PostgreSQL ni se usó MinIO real.

Un flujo completo permite terminar el objetivo indicado y comprobar el resultado. Parcial significa que hay avances pero faltan pasos, datos o verificación externa. Bloqueado significa que falla la acción central por HTTP. Los resultados no certifican producción, permisos, todos los casos de error ni una interfaz de usuario.

## Bloqueados

| Objetivo | Evidencia | Qué falta para darlo por terminado |
|---|---|---|
| Registrar despacho y administrador | POST /api/auth/registro devolvió 403. Hibernate intentó insertar el usuario con despacho_id 0 y falló la clave foránea. | Vincular el administrador al ID recién creado. Probar registro y primer ingreso sin preparar datos manualmente. |
| Registrar y consultar movimientos | POST /api/movimientos devolvió 500. Jackson no puede construir MovimientoProcesalDTO desde JSON. El historial quedó vacío. La prueba directa del servicio sí pasó. | Hacer que el DTO acepte JSON. Verificar por HTTP que el movimiento aparezca con autor y fechas. |

## Parciales

| Objetivo | Funciona | Qué queda |
|---|---|---|
| Alta directa y consulta de despachos | Listado y detalle | POST /api/despachos devolvió 500 con nombre nulo. El controlador importa RequestBody de Swagger. Enlazar el JSON con Spring o decidir si esta alta duplica el registro. |
| Gestionar clientes | Alta, listado, consulta, cambio de nombre y eliminación | Guardar teléfono y correo. En la relectura quedaron los valores originales pese al 200. |
| Abrir, actualizar y cerrar asuntos | Alta, consulta, edición del acto y eliminación de un expediente sin vínculos | El estado inicial y la descripción volvieron nulos. Al editar, la etapa siguió en 1 y el monto en 10 pese a solicitar 2 y 20. Implementar y comprobar cambios de etapa, campos, cierre y reapertura. |
| Gestionar tareas en Kanban | Crear, asignar y consultar en PENDIENTE | Exponer cambios de estado y confirmar que persisten al recargar. |
| Definir plantillas | Alta, listado y detalle con campos | El atributo requerido se guarda como verdadero y se devuelve falso. Corregir la conversión de CampoPlantilla a DTO. |
| Adjuntar, descargar y revisar documentos | Subida multipart, consulta, enlace y recuperación del mismo contenido con S3 simulado | Verificar contra MinIO real. El documento nace PENDIENTE y faltan operaciones de revisión e historial. |

## Completos en el alcance probado

| Objetivo | Resultado comprobado |
|---|---|
| Iniciar sesión con cuenta existente | Login correcto y uso de la API con la cuenta de prueba. |
| Gestionar usuarios | Crear, consultar, filtrar por rol, editar nombre, rol y estado activo, y dar de baja. |
| Administrar tipos de asunto | Crear, listar, modificar, releer y eliminar un tipo sin expedientes asociados. |
| Consultar etapas | Listado general y filtrado por tipo con seis etapas iniciales. |
| Agregar y consultar participantes | Asignar dos veces a la misma persona deja una sola entrada. Retirar participantes no está implementado. |
| Gestionar vencimientos | Crear, ordenar por fecha, consultar por asunto, completar y comprobar que sale de pendientes y se conserva en historial. |

## Evidencia

Pasaron 12 pruebas de Maven. Dos de arranque, seis de expedientes y cuatro de documentos y plantillas. Se pueden repetir desde api/api con `.\mvnw.cmd test`. La corrida HTTP adicional se hizo con un programa temporal y no forma parte de esas 12 pruebas. A continuación se conservan los resultados de la corrida final. Las rutas tienen el prefijo común /api/. Los valores de cliente son ficticios.

```text
FLOW POST auth/registro 403
FLOW POST auth/login 200
FLOW GET despachos 200 count=1
FLOW GET despachos/2 200 2
FLOW POST despachos 500
FLOW GET usuarios 200 count=1
FLOW POST usuarios 201 3
FLOW GET usuarios/3 200 3
FLOW GET usuarios/rol/PROYECTISTA 200 count=1
FLOW PUT usuarios/3 200 3
FLOW GET usuarios/3 200 3
CHECK usuario /nombre="Lucas"
CHECK usuario /rol="COORDINADOR"
CHECK usuario /activo=false
FLOW DELETE usuarios/3 204
FLOW GET usuarios 200 count=1
FLOW GET tipo-asunto 200 count=1
FLOW GET etapas 200 count=6
FLOW GET etapas/tipo-asunto/1 200 count=6
FLOW POST tipo-asunto 201 2
FLOW PUT tipo-asunto/2 200 2
FLOW GET tipo-asunto/2 200 2
CHECK tipo /nombre="Laboral"
FLOW DELETE tipo-asunto/2 204
FLOW GET tipo-asunto 200 count=1
FLOW POST clientes 201 1
FLOW GET clientes 200 count=1
FLOW PUT clientes/1 200 1
FLOW GET clientes/1 200 1
CHECK cliente /nombre="Nuevo"
CHECK cliente /telefono="123"
CHECK cliente /email="uno@example.invalid"
FLOW POST clientes 201 2
FLOW DELETE clientes/2 204
FLOW GET clientes 200 count=1
FLOW POST plantillas 200 1
FLOW GET plantillas 200 count=1
FLOW GET plantillas/1 200 1
CHECK plantilla /campos/0/requerido=false
CHECK plantilla /campos/0/nombreKey="monto"
FLOW GET documentos 200 count=0
FLOW POST asuntos 200 1
FLOW GET asuntos 200 count=1
FLOW GET asuntos/1 200 1
CHECK alta /estado=null
CHECK alta /descripcion=null
CHECK alta /camposDinamicos={"monto":10}
CHECK alta /etapaActual/nombre="Demanda"
FLOW PUT asuntos/1 200 1
FLOW GET asuntos/1 200 1
CHECK editar /actoImpugnar="Editado"
CHECK editar /estado=null
CHECK editar /etapaProcesalId=1
CHECK editar /camposDinamicos={"monto":10}
FLOW POST asuntos/1/participantes/2 200
FLOW POST asuntos/1/participantes/2 200
FLOW GET asuntos/1/participantes 200 count=1
FLOW POST movimientos 500
FLOW GET movimientos/asunto/1 200 count=0
CHECK mov /0/titulo=
CHECK mov /0/fechaMovimiento=
CHECK mov /0/fechaVencimiento=
FLOW POST vencimientos 200 1
FLOW GET vencimientos/pendientes 200 count=1
FLOW GET vencimientos/asunto/1 200 count=1
FLOW PUT vencimientos/1/completar 200
FLOW GET vencimientos/pendientes 200 count=0
FLOW GET vencimientos/asunto/1 200 count=1
CHECK fin /0/completado=true
FLOW POST tareas 201 1
FLOW GET tareas 200 count=1
FLOW GET tareas/1 200 1
CHECK tarea /titulo="Revisar"
CHECK tarea /estado="PENDIENTE"
CHECK tarea /usuarioAsignado/nombre="Ana"
FLOW POST documentos 201
FLOW GET documentos 200 count=1
FLOW GET documentos/1 200 1
CHECK detalle /nombre="demo.txt"
CHECK detalle /estadoRevision="PENDIENTE"
FLOW GET documentos/1/descargar 200
CHECK contenido=true
FLOW POST asuntos 200 2
FLOW DELETE asuntos/2 204
FLOW GET asuntos 200 count=1
```
