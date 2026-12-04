# Combustible, sacas y alertas — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** El parte recoge combustible y sacas, la devolución confirma las sacas, el personal ve de quién eran las sacas encontradas, y la app avisa de partes que faltan y furgonetas sin devolver.

**Architecture:** El backend guarda las respuestas en `vehicle_inspections` (V17) y calcula las alertas en un `AttentionService` que usan a la vez un endpoint de consulta y un job programado con deduplicación en `reminders_sent`. El «parte anterior» solo viaja en las respuestas de personal (`forStaff`). La app y el panel web leen los campos nuevos y repiten las mismas palabras.

**Tech Stack:** Backend `~/mnt/Nopar` (Spring Boot 4, JPA, Flyway, Mockito, Testcontainers); app `~/mnt/AndroidStudioProjects/NoparApp` (Kotlin, Compose, kotlinx.serialization, JUnit); web `~/mnt/victo/IdeaProjects/nopar-web` (Next.js, TypeScript, vitest).

**Spec:** `docs/superpowers/specs/2026-12-01-sacas-combustible-alertas-design.md` (repo del backend). Léela antes de empezar.

## Global Constraints

- Los ficheros están en el ordenador de Víctor: se editan con `device_bash`. El sandbox no compila Java, Kotlin ni TypeScript: se verifica leyendo el código y balanceando llaves; los pasos «Run» los ejecuta Víctor (`./mvnw test` con Docker, `.\gradlew testDebugUnitTest`, `npm test`) y se anotan como pendientes.
- Nada de commits hasta que Víctor diga «commit»; nunca push. Por eso los tasks acaban en «Punto de control», no en commit.
- Textos de cara al usuario y comentarios en español, tuteo. Tests del backend: `givenX_whenY_thenZ`; tests de la app: nombres en español.
- Campos nuevos obligatorios en la API: `fuelLevel`, `sacksInside` (parte), `sacksReturned` (devolución). La app antigua recibirá 400 con el mensaje del campo: se despliegan backend y APK a la vez.
- `FuelLevel` = FULL, THREE_QUARTERS, HALF, QUARTER, RESERVE (etiquetas: Lleno, ¾, ½, ¼, Reserva).
- Combustible y sacas no dejan el parte en SUBMITTED, no publican `InspectionSubmittedEvent` y no cambian el estado de la furgoneta.
- Avisos informativos (gris, icono Info, no rojos): «Furgoneta distinta de la asignada», «Sacas dentro de la furgoneta», «No entregó las sacas al devolver».
- Alertas: tick cada 5 min, gracia 15 min tras la hora de la ola, «sin devolver» desde las 20:00, zona Europe/Madrid (la JVM ya va en Madrid).
- El conductor nunca recibe datos del conductor anterior.

## Review Focus

- Un conductor que lista sus partes (`GET /api/v1/inspections/driver/me`) o crea uno no debe ver nunca `previousUse` (Task 3).
- Primer parte de una furgoneta con «hay sacas dentro»: no hay parte anterior; no debe fallar ni inventar un conductor (Tasks 1 y 3).
- Un turno añadido tarde (después de la hora de aviso) no recibe un recordatorio al instante (Task 4).
- Dos ticks seguidos, un reinicio o dos instancias no repiten un push; una clave duplicada se salta sin romper el job (Task 5).
- Una furgoneta devuelta, o rechazada y en MAINTENANCE, nunca sale como «sin devolver» (Task 4).

---

### Task 1: Parte con combustible y sacas (backend)

**Files:**
- Create: `src/main/resources/db/migration/V17__sacks_fuel_reminders.sql`, `src/main/java/com/company/flota/entity/FuelLevel.java`
- Modify: `entity/VehicleInspection.java`, `dto/InspectionCreateRequest.java`, `service/InspectionService.java` (`createInspection`), `controller/InspectionController.java` (texto de Swagger)
- Test: `src/test/java/com/company/flota/service/InspectionServiceTest.java`, `controller/InspectionControllerTest.java`, `integration/PostgresIntegrationTest.java` y todo `new InspectionCreateRequest(` (grep)

**Interfaces:**
- Produces: `enum FuelLevel { FULL, THREE_QUARTERS, HALF, QUARTER, RESERVE }`; `InspectionCreateRequest` con dos componentes nuevos **al final**: `@NotNull(message = "Debe indicar el nivel de combustible") FuelLevel fuelLevel`, `@NotNull(message = "Debe indicar si hay sacas dentro de la furgoneta") Boolean sacksInside`; `VehicleInspection`: `FuelLevel getFuelLevel()`, `Boolean getSacksInside()`, `Boolean getSacksReturned()`, `Long getPreviousInspectionId()` y sus setters (`fuelLevel` con `@Enumerated(EnumType.STRING)`).

- [ ] **Step 1: Write the failing tests** in `InspectionServiceTest` (ampliar el helper de request del final con `fuelLevel` y `sacksInside`):

```java
// vehículo 5 AVAILABLE, checklist correcto, sin daños
@Test void givenFuelAndSacksOnly_whenCreateInspection_thenApprovedAndNoEvent()      // fuelLevel=RESERVE, sacksInside=false
  // saved.getStatus()==APPROVED; saved.getFuelLevel()==RESERVE; saved.getSacksInside()==false; verifyNoInteractions(eventPublisher)
@Test void givenSacksInside_whenCreateInspection_thenKeepsPreviousInspectionId()    // sacksInside=true
  // findFirstByVehicleIdOrderByInspectionDateDescIdDesc(5L) devuelve un parte con id 40
  // saved.getPreviousInspectionId()==40L; saved.getStatus()==APPROVED; verifyNoInteractions(eventPublisher)
@Test void givenSacksInsideAndNoPreviousParte_whenCreateInspection_thenPreviousIdIsNull()
  // findFirst... devuelve Optional.empty(); saved.getPreviousInspectionId() es null
@Test void givenNoSacksInside_whenCreateInspection_thenDoesNotLookForPrevious()
  // verify(inspectionRepository, never()).findFirstByVehicleIdOrderByInspectionDateDescIdDesc(any())
```
En `InspectionControllerTest`: `givenMissingFuelLevel_whenCreate_thenBadRequestWithMessage` y `givenMissingSacksInside_whenCreate_thenBadRequestWithMessage` (`jsonPath` contiene el mensaje del campo).

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=InspectionServiceTest,InspectionControllerTest` — Expected: FAIL (no compila: faltan `FuelLevel` y los componentes).

- [ ] **Step 3: Implement.** V17 con `ALTER TABLE vehicle_inspections ADD COLUMN fuel_level VARCHAR(20), ADD COLUMN sacks_inside BOOLEAN, ADD COLUMN sacks_returned BOOLEAN, ADD COLUMN previous_inspection_id BIGINT;` y `CREATE TABLE reminders_sent (id BIGSERIAL PRIMARY KEY, kind VARCHAR(30) NOT NULL, ref_id BIGINT NOT NULL, work_date DATE NOT NULL, sent_at TIMESTAMP NOT NULL, CONSTRAINT uq_reminders_sent UNIQUE (kind, ref_id, work_date));` (columnas planas, sin FK, como `shift_id`). En `createInspection`: guardar `fuelLevel` y `sacksInside`; si `Boolean.TRUE.equals(sacksInside)`, antes de `inspectionRepository.save(...)` buscar `findFirstByVehicleIdOrderByInspectionDateDescIdDesc(vehicle.getId())` y guardar su id (o null). `initialStatus` no se toca. Actualizar la descripción de Swagger del `POST`.

- [ ] **Step 4: Update call sites** de `new InspectionCreateRequest(` en `InspectionServiceTest`, `PostgresIntegrationTest` (≈ líneas 506 y 2657) y los JSON de `InspectionControllerTest` (añadir `"fuelLevel":"HALF","sacksInside":false`).

- [ ] **Step 5: Run** los mismos tests más `./mvnw -q test -Dtest=PostgresIntegrationTest` (valida V17; necesita Docker) — Expected: PASS.

- [ ] **Punto de control:** tests del backend en verde hasta aquí; sin commit.

---

### Task 2: Devolución con sacas (backend)

**Files:**
- Modify: `dto/VehicleReturnRequest.java`, `service/VehicleReturnService.java` (`returnVehicle`, `closeReport`), `controller/VehicleReturnController.java` (Swagger)
- Test: `service/VehicleReturnServiceTest.java`, `controller/VehicleReturnControllerTest.java` (línea ≈78), `integration/PostgresIntegrationTest.java` (≈555, 575, 586, 601)

**Interfaces:**
- Consumes: `VehicleInspection.setSacksReturned(Boolean)` (Task 1).
- Produces: `VehicleReturnRequest(Integer kilometers, String damagesReported, @NotNull(message = "Debe indicar si ha entregado las sacas") Boolean sacksReturned)`.

- [ ] **Step 1: Write the failing tests:**

```java
@Test void givenSacksNotReturned_whenReturnVehicle_thenLastReportKeepsTheAnswer()
  // request(sacksReturned=false); captor del parte guardado: getSacksReturned()==false
@Test void givenSacksReturned_whenReturnVehicle_thenLastReportKeepsTrue()
// VehicleReturnControllerTest
@Test void givenMissingSacksReturned_whenReturn_thenBadRequestWithMessage()  // "Debe indicar si ha entregado las sacas"
```
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=VehicleReturnServiceTest,VehicleReturnControllerTest` — Expected: FAIL (no compila).
- [ ] **Step 3: Implement.** Nuevo componente al final del record; `closeReport(report, vehicleReturn, photoPath, Boolean sacksReturned)` hace `report.setSacksReturned(sacksReturned)`. Sin cambio de estado ni push. Si no hay parte que cerrar, la respuesta se pierde (ya ocurre con la foto).
- [ ] **Step 4: Update call sites** de `new VehicleReturnRequest(` (añadir `true`/`false`) y los JSON de los tests de controlador.
- [ ] **Step 5: Run** los tests anteriores y `PostgresIntegrationTest` — Expected: PASS.
- [ ] **Punto de control:** sin commit.

---

### Task 3: Respuestas: campos nuevos y «parte anterior» solo para el personal

**Files:**
- Modify: `dto/InspectionResponse.java`, `repository/VehicleInspectionRepository.java`, `service/InspectionService.java`, `controller/DispatchInspectionController.java`, `controller/AdminInspectionController.java` (listado y `review`)
- Test: `dto/InspectionResponseTest.java`, `controller/DispatchInspectionControllerTest.java`, `controller/InspectionControllerTest.java`, `service/InspectionServiceTest.java`

**Interfaces:**
- Consumes: getters de Task 1.
- Produces:

```java
// InspectionResponse: componentes nuevos al final
FuelLevel fuelLevel, Boolean sacksInside, Boolean sacksReturned,
@JsonInclude(JsonInclude.Include.NON_NULL) PreviousUse previousUse
public record PreviousUse(String driverUsername, LocalDateTime returnedAt, Boolean sacksReturned) {}
public static InspectionResponse from(VehicleInspection i)                                   // previousUse siempre null
public static InspectionResponse forStaff(VehicleInspection i, Map<Long, VehicleInspection> previousById) // tolera id nulo o ausente
// VehicleInspectionRepository
@EntityGraph(VehicleInspection.WITH_DETAILS) List<VehicleInspection> findWithDetailsByIdIn(Collection<Long> ids);
// InspectionService
@Transactional(readOnly = true) public Map<Long, VehicleInspection> previousInspectionsOf(Collection<VehicleInspection> inspections)
```

- [ ] **Step 1: Write the failing tests:**

```java
// InspectionResponseTest
@Test void from_neverCarriesPreviousUse()                    // parte con previousInspectionId=40 → from(i).previousUse() es null
@Test void forStaff_buildsPreviousUseFromThePreviousInspection()
  // anterior: conductor "pedro", returnedAt 2026-11-30T19:40, sacksReturned true → new PreviousUse("pedro", ese instante, true)
@Test void forStaff_withoutPreviousId_orNotInMap_hasNoPreviousUseAndDoesNotThrow()   // Map.of() y id nulo / id 40 ausente
// InspectionServiceTest
@Test void previousInspectionsOf_loadsOnlyReferencedOnesInOneQuery()   // ids {40, null} → verify findWithDetailsByIdIn(Set.of(40L)) una vez; sin ids → no se llama
// DispatchInspectionControllerTest
@Test void givenAManager_whenGetInspections_thenPreviousUseIsShown()     // servicio devuelve el mapa; jsonPath $.content[0].previousUse.driverUsername == "pedro"
// InspectionControllerTest
@Test void givenADriver_whenGetMyInspections_thenNoPreviousUseKey()      // jsonPath $.content[0].previousUse doesNotExist
```
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=InspectionResponseTest,InspectionServiceTest,DispatchInspectionControllerTest,InspectionControllerTest` — Expected: FAIL.
- [ ] **Step 3: Implement.** `forStaff` construye `PreviousUse` desde el parte anterior del mapa (usuario del conductor, `returnedAt`, `sacksReturned`); `from` y la respuesta del `POST` usan `from`. En los dos controladores de personal: `var previous = inspectionService.previousInspectionsOf(page.getContent());` y mapear con `i -> InspectionResponse.forStaff(i, previous)`; en `review`, mapa de una sola entrada.
- [ ] **Step 4: Run** los mismos tests — Expected: PASS.
- [ ] **Punto de control:** sin commit.

---

### Task 4: `AttentionService` y `GET /api/v1/dispatch/attention`

**Files:**
- Create: `config/ClockConfig.java` (`@Bean Clock clock()` = `Clock.systemDefaultZone()`), `service/AttentionService.java`, `dto/AttentionResponse.java`, `controller/DispatchAttentionController.java`
- Modify: `repository/VehicleInspectionRepository.java`
- Test: `service/AttentionServiceTest.java`, `controller/DispatchAttentionControllerTest.java`, `integration/PostgresIntegrationTest.java`

**Interfaces:**
- Produces:

```java
public AttentionService(ShiftAssignmentRepository shifts, VehicleInspectionRepository inspections, Clock clock,
        @Value("${application.inspection.reminders.missing-grace-minutes:15}") int graceMinutes,
        @Value("${application.inspection.reminders.unreturned-after:20:00}") String unreturnedAfter)
@Transactional(readOnly = true) public Snapshot snapshot()
public record Snapshot(List<MissingInspection> missingInspections, List<UnreturnedVehicle> unreturnedVehicles)
public record MissingInspection(Long shiftId, Long driverId, String driverUsername, String licensePlate, String waveName, LocalTime waveStartTime)
public record UnreturnedVehicle(Long inspectionId, Long driverId, String driverUsername, String licensePlate, LocalDateTime since)
// VehicleInspectionRepository
@Query("select distinct i.driver.id from VehicleInspection i where i.inspectionDate >= :from and i.inspectionDate < :to")
List<Long> findDriverIdsWithInspectionBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to)
@EntityGraph(VehicleInspection.WITH_DETAILS) @Query("select i from VehicleInspection i where i.inspectionDate >= :from and i.inspectionDate < :to and i.returnedAt is null and i.vehicle.status = :status order by i.inspectionDate")
List<VehicleInspection> findOpenBetween(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to, @Param("status") Vehicle.VehicleStatus status)
// AttentionResponse: record(List<MissingInspectionItem> missingInspections, List<UnreturnedVehicleItem> unreturnedVehicles) con from(Snapshot)
// MissingInspectionItem(Long shiftId, String driverUsername, String licensePlate, String waveName, LocalTime waveStartTime)
// UnreturnedVehicleItem(Long inspectionId, String driverUsername, String licensePlate, LocalDateTime since)
```
Reglas: hoy = `LocalDate.now(clock)`. Falta el parte si hay turno hoy, `max(hoy.atTime(ola.startTime), turno.createdAt) + gracia <= ahora` y el conductor no está en `findDriverIdsWithInspectionBetween(hoy 00:00, mañana 00:00)`. Sin devolver si `ahora.toLocalTime() >= unreturnedAfter` y está en `findOpenBetween(hoy 00:00, mañana 00:00, IN_USE)`. Turnos: `shifts.findInRange(hoy, hoy)`.

- [ ] **Step 1: Write the failing tests** (`Clock.fixed` en 2026-12-02, zona Europe/Madrid; ola 09:30; gracia 15; `unreturnedAfter` «20:00»):

```java
@Test void givenNow0944_whenSnapshot_thenNobodyIsMissingYet()
@Test void givenNow0945AndNoParte_whenSnapshot_thenDriverIsMissing()            // MissingInspection("pedro", "1234ABC", ola, 09:30)
@Test void givenDriverWithParteToday_whenSnapshot_thenNotMissing()              // findDriverIds... devuelve su id
@Test void givenShiftCreatedAt1000_whenNow1010_thenNotMissing_andAt1015Missing() // turno tardío: aviso a createdAt + 15 min
@Test void givenNow1959_thenNoUnreturned_andAt2000_thenOpenParteIsListed()      // findOpenBetween(..., IN_USE) stub
// PostgresIntegrationTest
@Test void givenOpenReturnedAndMaintenanceVans_whenFindOpenBetween_thenOnlyOpenOnesOfVehiclesInUse()
// DispatchAttentionControllerTest (WebMvcTest + SecurityConfig, como DispatchInspectionControllerTest)
@Test void givenNoToken_thenUnauthorized() ; givenADriver_thenForbidden() ; givenAManager_thenOkWithBothLists()
```
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=AttentionServiceTest,DispatchAttentionControllerTest` — Expected: FAIL.
- [ ] **Step 3: Implement** según las interfaces; `@PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")` en `@RequestMapping("/api/v1/dispatch/attention")` (la ruta ya la reserva `SecurityConfig` a esos roles).
- [ ] **Step 4: Run** los tests anteriores y `PostgresIntegrationTest` — Expected: PASS.
- [ ] **Punto de control:** sin commit.

---

### Task 5: Recordatorios programados con push

**Files:**
- Create: `entity/ReminderSent.java`, `repository/ReminderSentRepository.java`, `service/InspectionReminderService.java`, `config/InspectionReminders.java` (envoltorio `@Scheduled`, como `NightlyVehicleReset`)
- Modify: `push/PushNotification.java`, `DESPLIEGUE.md` (propiedades y «desplegar backend y APK a la vez»)
- Test: `service/InspectionReminderServiceTest.java`, `push/PushNotificationTest.java`

**Interfaces:**
- Consumes: `AttentionService.snapshot()` (Task 4); `PushService.notifyUser(Long, PushNotification)` y `notifyRoles(Collection<User.Role>, PushNotification)`.
- Produces:

```java
@Entity @Table(name = "reminders_sent") class ReminderSent { Long id; Kind kind; Long refId; LocalDate workDate; LocalDateTime sentAt;
    enum Kind { MISSING_INSPECTION, UNRETURNED_VEHICLE, UNRETURNED_SUMMARY } }   // kind como EnumType.STRING
interface ReminderSentRepository extends JpaRepository<ReminderSent, Long> { boolean existsByKindAndRefIdAndWorkDate(ReminderSent.Kind kind, Long refId, LocalDate workDate); }
public int InspectionReminderService.sendDueReminders()        // devuelve cuántos push ha enviado; no transaccional
// PushNotification (data: type=reminder + kind)
static final String REMINDER_TYPE = "reminder";
public static PushNotification forMissingInspection(String licensePlate)   // «Te falta el parte de hoy» / «Furgoneta 1234ABC»; kind=missing_inspection
public static PushNotification forUnreturnedVehicle()                      // «Falta finalizar la jornada» / «Devuelve la furgoneta y entrega las sacas»; kind=unreturned_vehicle
public static PushNotification forUnreturnedSummary(List<String> lines)    // «Furgonetas sin devolver» / líneas «1234ABC (pedro)» unidas con coma y abreviadas a 140; kind=unreturned_summary
// config: @Scheduled(cron = "${application.inspection.reminders.cron:0 */5 * * * *}", zone = "${application.inspection.reminders.zone:Europe/Madrid}")
```
`ref_id`: `shiftId` para MISSING_INSPECTION, `inspectionId` para UNRETURNED_VEHICLE y `0` para UNRETURNED_SUMMARY. Orden por recordatorio: comprobar `exists…` → `saveAndFlush` de la fila → push (a lo sumo una vez; un `DataIntegrityViolationException` se salta). Resumen: clave `(UNRETURNED_SUMMARY, 0L, hoy)`, `notifyRoles(List.of(ADMIN, MANAGER), …)`. Cada envío dentro de su propio `try/catch` con log: un fallo no corta el resto.

- [ ] **Step 1: Write the failing tests** (Mockito estricto):

```java
@Test void givenMissingInspection_whenSend_thenPushesTheDriverOnceAndRecordsIt()           // notifyUser(7L, forMissingInspection("1234ABC")); saveAndFlush una vez
@Test void givenAlreadyRecorded_whenSend_thenNoSecondPush()                                // exists→true: verifyNoInteractions(pushService)
@Test void givenUnreturnedVehicles_whenSend_thenDriverPushPlusOneSummaryToStaff()          // notifyUser por conductor + un notifyRoles(List.of(ADMIN, MANAGER), …)
@Test void givenSummaryAlreadySentToday_whenSend_thenNoSummary()
@Test void givenDuplicateKeyOnInsert_whenSend_thenSkipsWithoutPushing()                    // saveAndFlush lanza DataIntegrityViolationException
@Test void givenPushFails_whenSend_thenTheRestStillGoOut()                                 // el primer notifyUser lanza; el segundo se envía
// PushNotificationTest: tres tests, uno por fábrica: título, cuerpo, data.type == "reminder" y data.kind
```
- [ ] **Step 2: Run** `./mvnw -q test -Dtest=InspectionReminderServiceTest,PushNotificationTest` — Expected: FAIL.
- [ ] **Step 3: Implement** según las interfaces y el orden descrito; documentar en `DESPLIEGUE.md` las cuatro propiedades `application.inspection.reminders.{cron,zone,missing-grace-minutes,unreturned-after}` (con `-` en `cron` se desactiva).
- [ ] **Step 4: Run** los tests anteriores y el contexto completo `./mvnw -q test -Dtest=FlotaApplicationTests` — Expected: PASS.
- [ ] **Punto de control:** backend completo en verde; sin commit.

---

### Task 6: App — combustible y sacas en el parte y en finalizar jornada

**Files:** (`app/src/main/java/com/company/flota/…`)
- Create: `ui/inspections/FuelLevel.kt`, `ui/inspections/FuelQuestion.kt`
- Modify: `data/Models.kt`, `ui/inspections/InspectionFormViewModel.kt`, `ui/inspections/InspectionFormScreen.kt`, `ui/returns/ReturnFormViewModel.kt`, `ui/returns/ReturnFormScreen.kt`
- Test: `app/src/test/java/com/company/flota/FormMissingTest.kt`, `InspectionFormPhotosTest.kt`, `ReturnFormPhotoTest.kt`, `ApiContractTest.kt`

**Interfaces:**
- Produces:

```kotlin
enum class FuelLevel(val api: String, val label: String) { FULL("FULL","Lleno"), THREE_QUARTERS("THREE_QUARTERS","¾"), HALF("HALF","½"), QUARTER("QUARTER","¼"), RESERVE("RESERVE","Reserva");
    companion object { fun fromApi(code: String?): FuelLevel? } }
// Models.kt
InspectionRequest(+ val fuelLevel: String, val sacksInside: Boolean)    // al final
VehicleReturnRequest(+ val sacksReturned: Boolean)                      // al final
// InspectionFormUi(+ val fuelLevel: FuelLevel? = null, val sacksInside: Boolean? = null); VM: fun setFuelLevel(FuelLevel); fun setSacksInside(Boolean)
// ReturnFormUi(+ val sacksReturned: Boolean? = null); VM: fun setSacksReturned(Boolean)
@Composable internal fun FuelQuestion(selected: FuelLevel?, enabled: Boolean, onSelect: (FuelLevel) -> Unit)  // FlowRow de FilterChip, ninguno marcado
```
Pantalla del parte, dentro de «Revisión», tras la foto de la baliza: `FuelQuestion` («Combustible») y `ChecklistQuestion(title = "Sacas", okLabel = "No hay sacas dentro", problemLabel = "Hay sacas dentro", answer = ui.sacksInside?.not(), onAnswer = { ok -> vm.setSacksInside(!ok) })`. `missing`: la revisión pasa a listar `neumáticos`, `luces`, `baliza V16`, `combustible`, `sacas` (con `listWithY`); `hasProgress` incluye ambos; `checklistProblem` **no** cambia. Pantalla de devolución: tras la pregunta de daños, `ChecklistQuestion(title = "Sacas vacías y plegadas", okLabel = "Las he entregado en la base", problemLabel = "No las he entregado", …)` y debajo el texto «Si las dejas dentro, quien coja mañana la furgoneta las encontrará.»; `missing` añade «las sacas» tras la pregunta de daños; `hasProgress` la incluye.

- [ ] **Step 1: Write the failing tests:**

```kotlin
// FormMissingTest (el helper complete() añade fuelLevel = HALF, sacksInside = false)
assertEquals("Falta: elegir la furgoneta, los kilómetros, la foto del cuentakilómetros, la revisión (neumáticos, luces, baliza V16, combustible y sacas), la pregunta de daños, las 4 fotos del exterior y aceptar las condiciones.", missingText(InspectionFormUi().missing))
assertEquals(listOf("la revisión (combustible)"), complete().copy(fuelLevel = null).missing)
assertEquals(listOf("la revisión (sacas)"), complete().copy(sacksInside = null).missing)
assertEquals(listOf("la revisión (combustible y sacas)"), complete().copy(fuelLevel = null, sacksInside = null).missing)
assertTrue(InspectionFormUi(fuelLevel = FuelLevel.QUARTER).hasProgress)
assertFalse(complete().copy(sacksInside = true).checklistProblem); assertTrue(complete().copy(sacksInside = true).canSubmit)
// devolución
assertEquals("Falta: los kilómetros, la foto del cuentakilómetros, la pregunta de daños y las sacas.", missingText(ReturnFormUi(loading = false, vehicle = vehicle).missing))
assertFalse(completeReturn().copy(sacksReturned = null).canSubmit)
// ApiContractTest
// InspectionRequest(..., fuelLevel = "HALF", sacksInside = false) serializa "fuelLevel":"HALF" y "sacksInside":false
// VehicleReturnRequest(1200, null, true) serializa "sacksReturned":true
```
- [ ] **Step 2: Run** `.\gradlew testDebugUnitTest --tests "*FormMissingTest" --tests "*ApiContractTest"` — Expected: FAIL (no compila).
- [ ] **Step 3: Implement** según las interfaces; actualizar los helpers de `InspectionFormPhotosTest` y `ReturnFormPhotoTest` (respuestas completas) y `submit()` de ambos ViewModels (`?: return` en los nuevos campos).
- [ ] **Step 4: Run** `.\gradlew testDebugUnitTest` — Expected: PASS.
- [ ] **Punto de control:** sin commit.

---

### Task 7: App — tarjeta de revisión (combustible, sacas y parte anterior)

**Files:** `ui/review/ReviewText.kt`, `ui/review/InspectionReviewScreen.kt`, `data/Models.kt`; test `ReviewTextTest.kt`, `ApiContractTest.kt`

**Interfaces:**
- Consumes: `FuelLevel.fromApi` (Task 6).
- Produces:

```kotlin
// Models.kt: Inspection(+ val fuelLevel: String? = null, val sacksInside: Boolean? = null, val sacksReturned: Boolean? = null, val previousUse: PreviousUse? = null)
@Serializable data class PreviousUse(val driverUsername: String? = null, val returnedAt: String? = null, val sacksReturned: Boolean? = null)
internal const val SACKS_INSIDE_ISSUE = "Sacas dentro de la furgoneta"
internal const val SACKS_NOT_RETURNED_ISSUE = "No entregó las sacas al devolver"
// inspectionIssues añade tras OTHER_VAN_ISSUE: SACKS_INSIDE_ISSUE (sacksInside == true) y SACKS_NOT_RETURNED_ISSUE (sacksReturned == false)
internal fun isSevereIssue(issue: String): Boolean        // false también para los dos nuevos
internal fun fuelLine(inspection: Inspection): String?     // «Combustible: ½»; null si no hay nivel conocido
internal fun previousUseLine(previous: PreviousUse?): String?
```
La tarjeta enseña `fuelLine` bajo la fecha y los kilómetros, y `previousUseLine(inspection.previousUse)` bajo los avisos cuando `sacksInside == true`, en `bodySmall` y `onSurfaceVariant`.

- [ ] **Step 1: Write the failing tests** (`ReviewTextTest`):

```kotlin
assertEquals(listOf(SACKS_INSIDE_ISSUE), inspectionIssues(clean().copy(sacksInside = true)))
assertEquals(listOf(SACKS_NOT_RETURNED_ISSUE), inspectionIssues(clean().copy(sacksReturned = false)))
assertFalse(hasSevereIssues(inspectionIssues(clean().copy(sacksInside = true, sacksReturned = false))))
assertEquals("Combustible: ½", fuelLine(clean().copy(fuelLevel = "HALF"))); assertNull(fuelLine(clean())); assertNull(fuelLine(clean().copy(fuelLevel = "X")))
assertEquals("Última devolución: pedro, 30 nov 2026, 19:40 · declaró que entregó las sacas", previousUseLine(PreviousUse("pedro", "2026-11-30T19:40:00", true)))
assertEquals("Última devolución: pedro, 30 nov 2026, 19:40 · declaró que no las entregó", previousUseLine(PreviousUse("pedro", "2026-11-30T19:40:00", false)))
assertEquals("Última devolución: pedro, 30 nov 2026, 19:40", previousUseLine(PreviousUse("pedro", "2026-11-30T19:40:00", null)))
assertEquals("Del uso anterior (pedro): sin devolución registrada", previousUseLine(PreviousUse("pedro", null, null)))
assertNull(previousUseLine(null))
// ApiContractTest: un parte con "previousUse":{"driverUsername":"pedro","returnedAt":"...","sacksReturned":true} y "fuelLevel":"HALF" se decodifica
```
- [ ] **Step 2: Run** `.\gradlew testDebugUnitTest --tests "*ReviewTextTest" --tests "*ApiContractTest"` — Expected: FAIL.
- [ ] **Step 3: Implement** según las interfaces; la tarjeta usa el icono Info y color neutro para los avisos no severos (ya lo hace con `isSevereIssue`).
- [ ] **Step 4: Run** `.\gradlew testDebugUnitTest` — Expected: PASS.
- [ ] **Punto de control:** sin commit.

---

### Task 8: App — tarjetas «sin parte» y «sin devolver» en el inicio

**Files:** `data/Models.kt`, `data/FlotaApi.kt`, `data/Repositories.kt` (`TodayScheduleRepository`), `ui/dispatch/Attention.kt`, `ui/dispatch/AttentionText.kt`, `ui/dispatch/DispatchScreen.kt`, `push/FlotaMessagingService.kt` (comentario de tipos), `README.md`; test `AttentionTextTest.kt`, `ApiContractTest.kt`

**Interfaces:**
- Produces:

```kotlin
@Serializable data class MissingInspectionItem(val shiftId: Long, val driverUsername: String, val licensePlate: String, val waveName: String, val waveStartTime: String? = null)
@Serializable data class UnreturnedVehicleItem(val inspectionId: Long, val driverUsername: String, val licensePlate: String, val since: String? = null)
@Serializable data class DispatchAttention(val missingInspections: List<MissingInspectionItem> = emptyList(), val unreturnedVehicles: List<UnreturnedVehicleItem> = emptyList())
// FlotaApi: @GET("api/v1/dispatch/attention") suspend fun dispatchAttention(): DispatchAttention
// TodayScheduleRepository: suspend fun attention(): Result<DispatchAttention> = apiCall { api.dispatchAttention() }
// AttentionUi(+ val missingInspections: List<MissingInspectionItem> = emptyList(), val unreturnedVehicles: List<UnreturnedVehicleItem> = emptyList())
// AttentionViewModel(vehicles, review, schedule: TodayScheduleRepository, watchFleet: Boolean)  — container.todayShifts
// AttentionText.kt
internal fun missingInspectionsTitle(count: Int): String            // «1 conductor sin parte» / «N conductores sin parte»
internal fun missingInspectionsDetail(items: List<MissingInspectionItem>): String   // «pedro (Ola 1), ana (Ola 1) y 1 más» (hasta 3 nombres)
internal fun unreturnedTitle(count: Int): String                    // «1 furgoneta sin devolver» / «N furgonetas sin devolver»
internal fun unreturnedDetail(items: List<UnreturnedVehicleItem>): String           // «1234ABC (pedro), 5678DEF (ana) y 1 más»
// attentionItems(…, onOpenTodayShifts: () -> Unit): dos tarjetas más, tono NOTICE (iconos Person e Info), tocan → abrir turnos de hoy
```
`DispatchScreen`: pasa `container.todayShifts` al ViewModel, `onOpenTodayShifts` a `attentionItems`, y reconsulta `attentionVm.refresh()` también con el push de tipo `reminder` (constante junto a `INSPECTION_PUSH_TYPE`).

- [ ] **Step 1: Write the failing tests:**

```kotlin
assertEquals("1 conductor sin parte", missingInspectionsTitle(1)); assertEquals("3 conductores sin parte", missingInspectionsTitle(3))
assertEquals("pedro (Ola 1), ana (Ola 1), luis (Ola 2) y 2 más", missingInspectionsDetail(cinco))
assertEquals("pedro (Ola 1) y ana (Ola 1)", missingInspectionsDetail(dos))
assertEquals("1 furgoneta sin devolver", unreturnedTitle(1)); assertEquals("2 furgonetas sin devolver", unreturnedTitle(2))
assertEquals("1234ABC (pedro), 5678DEF (ana), 9012GHI (luis) y 1 más", unreturnedDetail(cuatro))
assertEquals("1234ABC (pedro) y 5678DEF (ana)", unreturnedDetail(dos))
// ApiContractTest: {"missingInspections":[…],"unreturnedVehicles":[…]} se decodifica; con {} da listas vacías
```
- [ ] **Step 2: Run** `.\gradlew testDebugUnitTest --tests "*AttentionTextTest" --tests "*ApiContractTest"` — Expected: FAIL.
- [ ] **Step 3: Implement** según las interfaces; en `refresh()` lanzar `schedule.attention()` junto a las otras dos consultas y, si falla, conservar lo que había (igual que el resto).
- [ ] **Step 4: Run** `.\gradlew testDebugUnitTest` — Expected: PASS.
- [ ] **Punto de control:** sin commit.

---

### Task 9: Panel web — combustible, sacas y parte anterior

**Files:** `src/lib/inspection-rules.ts`, `src/lib/inspection-rules.test.ts`, `src/app/(panel)/partes/inspections-board.tsx`

**Interfaces:**
- Produces: `Inspection` añade `fuelLevel: string | null; sacksInside: boolean | null; sacksReturned: boolean | null; previousUse: { driverUsername: string; returnedAt: string | null; sacksReturned: boolean | null } | null`; `export const FUEL_LABELS: Record<string, string>` (`FULL: "Lleno"`, `THREE_QUARTERS: "¾"`, `HALF: "½"`, `QUARTER: "¼"`, `RESERVE: "Reserva"`); `inspectionIssues` añade `"Sacas dentro de la furgoneta"` y `"No entregó las sacas al devolver"` (mismas palabras que la app, tras el aviso de furgoneta distinta).

- [ ] **Step 1: Write the failing tests** (`inspection-rules.test.ts`):

```ts
expect(inspectionIssues(inspection({ sacksInside: true }))).toEqual(["Sacas dentro de la furgoneta"]);
expect(inspectionIssues(inspection({ sacksReturned: false }))).toEqual(["No entregó las sacas al devolver"]);
expect(normalizeInspectionPage(page([{ ...rawItem, fuelLevel: "HALF" }]))!.items[0].fuelLevel).toBe("HALF");
expect(normalizeInspectionPage(page([{ ...rawItem }]))!.items[0].previousUse).toBeNull();        // sin campo → null
expect(normalizeInspectionPage(page([{ ...rawItem, previousUse: { driverUsername: "pedro", returnedAt: "2026-11-30T19:40:00", sacksReturned: true } }]))!.items[0].previousUse)
  .toEqual({ driverUsername: "pedro", returnedAt: "2026-11-30T19:40:00", sacksReturned: true });
```
- [ ] **Step 2: Run** `npm test -- inspection-rules` — Expected: FAIL.
- [ ] **Step 3: Implement.** Normalizar con los ayudantes existentes (`bool`, `optionalText`, `isRecord`); un `fuelLevel` desconocido se conserva como texto y la etiqueta cae al código. En `inspections-board.tsx`: `<Fact label="Combustible">` con `FUEL_LABELS`, y bajo los avisos la línea del parte anterior cuando `sacksInside` es true, con el mismo estilo neutro que ya usa el aviso de furgoneta distinta.
- [ ] **Step 4: Run** `npm test` — Expected: PASS.
- [ ] **Punto de control:** sin commit.

---

### Task 10: Comprobación cruzada y entrega

**Files:** los tocados en los tasks 1–9.

- [ ] **Step 1: Call sites.** `grep` en los tres repos de `InspectionCreateRequest(`, `VehicleReturnRequest(`, `InspectionRequest(`, `AttentionViewModel(` y `attentionItems(`: ninguno con la firma antigua.
- [ ] **Step 2: Nombres JSON idénticos** en backend, app y web: `fuelLevel`, `sacksInside`, `sacksReturned`, `previousUse.{driverUsername,returnedAt,sacksReturned}`, `missingInspections[].{shiftId,driverUsername,licensePlate,waveName,waveStartTime}`, `unreturnedVehicles[].{inspectionId,driverUsername,licensePlate,since}`.
- [ ] **Step 3: Balance de llaves y paréntesis** de todos los ficheros Java, Kotlin y TS tocados (script de comprobación aproximada, quitando cadenas y comentarios).
- [ ] **Step 4: Informe a Víctor** en español: qué no se ha compilado ni ejecutado, los tres comandos de test, el orden de despliegue (backend y APK a la vez) y qué probar en el móvil (parte con combustible y sacas, finalizar jornada con sacas, tarjetas del inicio con un turno sin parte pasada la hora, un push de recordatorio).
