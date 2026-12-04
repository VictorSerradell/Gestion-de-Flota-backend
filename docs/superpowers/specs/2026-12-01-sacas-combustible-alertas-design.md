# Combustible, sacas y alertas de partes que faltan

Estado: pendiente de aprobación de Víctor. Afecta al backend (Gestión de Flota), a la app Android (Gestion-de-FlotaApp) y al panel web (Gestion-de-Flota-backend-web).

## Intención

Hoy el equipo de reparto de la estación coordina el parte matutino por WhatsApp y Google Forms. Lo que el formulario
de Gestión de Flota no recoge todavía, y WhatsApp sí pide, es el combustible y las sacas. Además, el encargado repite a mano
"RECORDAR TODOS EL FORMULARIO" porque no sabe quién lo ha hecho. Esto se añade para que Gestión de Flota sustituya de verdad esa
parte del chat y se pueda enseñar al dueño.

Las sacas son donde se llevan los paquetes. Al acabar el itinerario hay que volver a la base y entregar los paquetes
sin repartir y las sacas vacías, plegadas. A veces se olvidan o dan pereza y se quedan en la furgoneta; al día
siguiente el siguiente conductor reparte con ellas dentro y estorban. Lo que interesa es poder saber quién las dejó.

## Objetivos

1. Parte matutino con **combustible** (nivel) y **sacas** ("¿hay sacas dentro?"), como respuestas explícitas obligatorias.
2. Finalizar la jornada con **sacas** ("¿las has entregado en la base?"), respuesta explícita obligatoria.
3. Si por la mañana hay sacas dentro, el personal (administrador y encargado) ve de quién era la furgoneta antes y qué
   declaró al devolverla.
4. **Alertas**: aviso automático al conductor que no ha hecho el parte o no ha devuelto la furgoneta, y lista para el
   personal en el inicio de la app.

## No objetivos

- Foto del interior de la furgoneta, nivel de combustible al devolver, contar las sacas.
- Los paquetes sin repartir: los gestiona la app de Amazon.
- Bloquear el parte, la furgoneta o la jornada por sacas o por combustible.
- Un flujo de sanciones: Gestión de Flota enseña los datos, las decisiones son del encargado y del dueño.

## Anti-objetivos (sería un fallo aunque funcione)

- Que un conductor vea el nombre del conductor anterior. Solo lo ve el personal.
- Que combustible o sacas dejen un parte pendiente de revisión o manden una furgoneta al taller: llenaría de ruido a
  los administradores.
- Repetir el mismo push: cada recordatorio sale una sola vez por turno y día.

## Restricciones

- Los campos nuevos son obligatorios en la API (mismo criterio que el checklist). La app antigua recibirá 400 al
  enviar un parte o una devolución: se despliega el backend y se instala el APK nuevo a la vez.
- La JVM va en Europe/Madrid (Dockerfile): `LocalDate.now()` ya es la fecha de la estación. Los servicios nuevos
  reciben un `Clock` para poder probarlos.
- Un solo servidor en Railway; aun así los recordatorios son idempotentes (tabla de envíos con clave única).
- Las respuestas que ve el conductor (`GET /api/v1/inspections/driver/me`) nunca llevan datos del conductor anterior.

## Alternativas consideradas

**Sacas.** A) solo la pregunta de la mañana: sencilla, pero no dice de quién son. B) solo al devolver: recuerda en el
momento justo, pero es una autodeclaración y no detecta nada. **C) las dos, enlazadas (elegida por Víctor: "algo
así como la opción C", con la pregunta de la devolución como la principal).** El nombre del anterior solo se muestra al
personal.

**Combustible.** Sí/no (poco útil), foto del indicador (más fricción) o **cinco niveles** (lleno, ¾, ½, ¼, reserva;
elegido): rápido y comparable día a día.

**Alertas.** Solo tarjeta pasiva (requiere abrir la app) o **push al conductor + lista para el personal** (elegida): el
recordatorio le llega a quien falta, no a los 60.

## Diseño

### Datos (migración V17)

`vehicle_inspections`:
- `fuel_level` VARCHAR, nullable (los partes antiguos): FULL, THREE_QUARTERS, HALF, QUARTER, RESERVE.
- `sacks_inside` BOOLEAN, nullable: respuesta de la mañana (true = hay sacas dentro).
- `sacks_returned` BOOLEAN, nullable: respuesta al finalizar la jornada (true = entregadas). Se guarda en la misma
  fila que ya guarda la devolución (`returned_at`, kilómetros finales).
- `previous_inspection_id` BIGINT, nullable: solo cuando `sacks_inside` es true; apunta al parte anterior de esa
  furgoneta (el último con fecha anterior a este).

`reminders_sent` (nueva): `id`, `kind` (MISSING_INSPECTION, UNRETURNED_VEHICLE, UNRETURNED_SUMMARY), `ref_id`,
`work_date`, `sent_at`; clave única (`kind`, `ref_id`, `work_date`).

### Parte matutino

`InspectionCreateRequest` añade `fuelLevel` y `sacksInside` (`@NotNull`). `initialStatus` no cambia: ni el combustible
ni las sacas dejan el parte en SUBMITTED, y no se publica evento. Con `sacksInside = true` se busca el parte anterior de
la furgoneta y se guarda su id. La respuesta lleva `fuelLevel`, `sacksInside`, `sacksReturned`.

### Devolución

`VehicleReturnRequest` añade `sacksReturned` (`@NotNull`). No cambia el estado de la furgoneta ni dispara push; se
guarda en el parte.

### Lo que ve el personal

Las respuestas de `/api/v1/dispatch/inspections` y de administración añaden un bloque opcional con el parte anterior:
usuario, hora de devolución y qué declaró de las sacas (o ausencia de devolución). Se rellena con una sola consulta
por página (`findAllById`) y solo para los partes con `sacks_inside`. La respuesta del conductor no lo incluye.

### Recordatorios (tarea programada cada 5 minutos)

Configuración: `application.inspection.reminders.cron` (por defecto cada 5 min, "-" lo desactiva), `.zone`
(Europe/Madrid), `.missing-grace-minutes` (15), `.unreturned-after` (20:00).

- **Falta el parte:** turno de hoy cuya hora de aviso (la mayor entre hora de la ola + 15 min y la creación del turno
  + 15 min, para no avisar al instante a quien se añade tarde) ya pasó, y el conductor no tiene parte hoy → push al
  conductor ("Te falta el parte de hoy: furgoneta 1234ABC") y fila en `reminders_sent`.
- **Sin devolver:** a partir de las 20:00, parte de hoy sin `returned_at` con la furgoneta aún IN_USE → push al
  conductor ("Falta finalizar la jornada: devuelve la furgoneta y entrega las sacas") y, una vez al día, un resumen
  al personal con matrículas.

### Endpoint para el inicio

`GET /api/v1/dispatch/attention` (ADMIN, MANAGER) devuelve, calculado al momento con las mismas reglas, los conductores
sin parte (turno, matrícula, ola) y las furgonetas sin devolver (matrícula, conductor, desde cuándo).

### App Android

- Formulario del parte: "Combustible" (cinco opciones, ninguna marcada) y "Sacas" (No hay sacas dentro / Hay sacas
  dentro) dentro de Revisión; entran en `missing` y en `hasProgress`.
- Finalizar jornada: "Sacas vacías y plegadas" (Las he entregado en la base / No las he entregado) con el texto "Si las
  dejas dentro, quien coja mañana la furgoneta las encontrará."; entra en `missing`.
- Tarjeta de revisión: línea "Combustible: ½". Avisos en gris (informativos, no alarma): "Sacas dentro de la
  furgoneta", "No entregó las sacas al devolver", ambos con la línea del anterior cuando existe.
- Inicio de administradores y encargados: dos tarjetas nuevas en neutro, "N conductores sin parte" y "N furgonetas sin
  devolver", con nombres (hasta tres y "y N más"); al tocar abren los turnos de hoy. El push `reminder` abre el inicio.

### Panel web

`inspections-board.tsx` e `inspection-rules.ts` (con su test) muestran combustible y los dos avisos en las mismas
palabras que la app.

## Qué queda al criterio de quien construya

Textos exactos, nombres de columnas y de campos JSON dentro de lo descrito, el orden de las tarjetas en el inicio y
la forma de la consulta del parte anterior.

## Decisiones tomadas por Claude (a revisar)

1. Combustible y sacas son solo informativos (sin revisión, sin push).
2. Recordatorio al conductor 15 minutos después de la ola; sin devolver a las 20:00; ambos configurables.
3. No hay push a los encargados por parte que falta: lo ven en el inicio. Sí hay un resumen diario por furgonetas
   sin devolver.
4. Se mantiene la pregunta de la mañana (si se quitara, no habría forma de contrastar lo que declara quien devuelve).
5. Combustible solo en el parte, no al devolver.
