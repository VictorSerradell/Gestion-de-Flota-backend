package com.company.nopar.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "vehicle_inspections")
@NamedEntityGraph(
        name = VehicleInspection.WITH_DETAILS,
        attributeNodes = {
                @NamedAttributeNode("vehicle"),
                @NamedAttributeNode("driver"),
                @NamedAttributeNode("reviewedBy")
        })
public class VehicleInspection {

    /** Grafo que trae vehículo, conductor y revisor en la misma consulta (evita el N+1 al listar). */
    public static final String WITH_DETAILS = "VehicleInspection.withDetails";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User driver;

    @Column(nullable = false)
    private LocalDateTime inspectionDate = LocalDateTime.now();

    @Column(nullable = false)
    private Integer kilometers;

    // Campos del checklist de seguridad
    private Boolean tiresOk;
    private Boolean lightsOk;
    private Boolean beaconV16Present;

    // Campos para rutas de fotos y evidencias
    private String odometerPhotoPath;
    private String beaconPhotoPath;
    /** Foto exterior única de los partes anteriores a las cuatro fotos del exterior; los partes nuevos la dejan a null. */
    private String exteriorPhotosPath;

    // Las cuatro fotos del exterior: frontal, lateral izquierdo, lateral derecho y trasera (null en los partes antiguos)
    private String exteriorFrontPhotoPath;
    private String exteriorLeftPhotoPath;
    private String exteriorRightPhotoPath;
    private String exteriorRearPhotoPath;

    // La vuelta a base cierra el parte (V16): hora, kilómetros finales y foto del cuentakilómetros. Null mientras no
    // se haya devuelto la furgoneta (y en los partes anteriores a V16)
    private LocalDateTime returnedAt;
    private Integer returnKilometers;
    private String returnOdometerPhotoPath;

    @Column(columnDefinition = "TEXT")
    private String damagesReported;

    private Boolean acceptedExclusiveUse;
    private Boolean acceptedLiability;
    private Boolean acceptedCleanliness;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InspectionStatus status;

    // Trazabilidad de la revisión: se rellenan solo cuando un administrador aprueba o rechaza
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by")
    private User reviewedBy;

    private LocalDateTime reviewedAt;

    // Enlace informativo con el cuadrante (V7): el turno que el conductor tenía ese día, si lo tenía, y si la
    // furgoneta del parte era la asignada en él. Nunca bloquea el parte
    @Column(name = "shift_id")
    private Long shiftId;

    @Column(name = "matches_assigned_vehicle")
    private Boolean matchesAssignedVehicle;

    // Combustible y sacas (V17): lo declara el conductor y es solo informativo. Nulos en los partes antiguos
    @Enumerated(EnumType.STRING)
    @Column(name = "fuel_level")
    private FuelLevel fuelLevel;

    /** true si al coger la furgoneta había sacas dentro. */
    @Column(name = "sacks_inside")
    private Boolean sacksInside;

    /** Se declara al finalizar la jornada: true si entregó las sacas en la base. */
    @Column(name = "sacks_returned")
    private Boolean sacksReturned;

    /** El parte anterior de la misma furgoneta; solo se guarda cuando había sacas dentro. */
    @Column(name = "previous_inspection_id")
    private Long previousInspectionId;

    public enum InspectionStatus {
        SUBMITTED, APPROVED, REJECTED
    }

    public VehicleInspection() {
    }

    // Getters y Setters completos
    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public Vehicle getVehicle() { return vehicle; }
    public void setVehicle(Vehicle vehicle) { this.vehicle = vehicle; }

    public User getDriver() { return driver; }
    public void setDriver(User driver) { this.driver = driver; }

    public LocalDateTime getInspectionDate() { return inspectionDate; }
    public void setInspectionDate(LocalDateTime inspectionDate) { this.inspectionDate = inspectionDate; }

    public Integer getKilometers() { return kilometers; }
    public void setKilometers(Integer kilometers) { this.kilometers = kilometers; }

    public Boolean getTiresOk() { return tiresOk; }
    public void setTiresOk(Boolean tiresOk) { this.tiresOk = tiresOk; }

    public Boolean getLightsOk() { return lightsOk; }
    public void setLightsOk(Boolean lightsOk) { this.lightsOk = lightsOk; }

    public Boolean getBeaconV16Present() { return beaconV16Present; }
    public void setBeaconV16Present(Boolean beaconV16Present) { this.beaconV16Present = beaconV16Present; }

    public String getOdometerPhotoPath() { return odometerPhotoPath; }
    public void setOdometerPhotoPath(String odometerPhotoPath) { this.odometerPhotoPath = odometerPhotoPath; }

    public String getBeaconPhotoPath() { return beaconPhotoPath; }
    public void setBeaconPhotoPath(String beaconPhotoPath) { this.beaconPhotoPath = beaconPhotoPath; }

    public String getExteriorPhotosPath() { return exteriorPhotosPath; }
    public void setExteriorPhotosPath(String exteriorPhotosPath) { this.exteriorPhotosPath = exteriorPhotosPath; }

    public String getExteriorFrontPhotoPath() { return exteriorFrontPhotoPath; }
    public void setExteriorFrontPhotoPath(String exteriorFrontPhotoPath) { this.exteriorFrontPhotoPath = exteriorFrontPhotoPath; }

    public String getExteriorLeftPhotoPath() { return exteriorLeftPhotoPath; }
    public void setExteriorLeftPhotoPath(String exteriorLeftPhotoPath) { this.exteriorLeftPhotoPath = exteriorLeftPhotoPath; }

    public String getExteriorRightPhotoPath() { return exteriorRightPhotoPath; }
    public void setExteriorRightPhotoPath(String exteriorRightPhotoPath) { this.exteriorRightPhotoPath = exteriorRightPhotoPath; }

    public String getExteriorRearPhotoPath() { return exteriorRearPhotoPath; }
    public void setExteriorRearPhotoPath(String exteriorRearPhotoPath) { this.exteriorRearPhotoPath = exteriorRearPhotoPath; }

    public LocalDateTime getReturnedAt() { return returnedAt; }
    public void setReturnedAt(LocalDateTime returnedAt) { this.returnedAt = returnedAt; }

    public Integer getReturnKilometers() { return returnKilometers; }
    public void setReturnKilometers(Integer returnKilometers) { this.returnKilometers = returnKilometers; }

    public String getReturnOdometerPhotoPath() { return returnOdometerPhotoPath; }
    public void setReturnOdometerPhotoPath(String returnOdometerPhotoPath) { this.returnOdometerPhotoPath = returnOdometerPhotoPath; }

    public String getDamagesReported() { return damagesReported; }
    public void setDamagesReported(String damagesReported) { this.damagesReported = damagesReported; }

    public Boolean getAcceptedExclusiveUse() { return acceptedExclusiveUse; }
    public void setAcceptedExclusiveUse(Boolean acceptedExclusiveUse) { this.acceptedExclusiveUse = acceptedExclusiveUse; }

    public Boolean getAcceptedLiability() { return acceptedLiability; }
    public void setAcceptedLiability(Boolean acceptedLiability) { this.acceptedLiability = acceptedLiability; }

    public Boolean getAcceptedCleanliness() { return acceptedCleanliness; }
    public void setAcceptedCleanliness(Boolean acceptedCleanliness) { this.acceptedCleanliness = acceptedCleanliness; }

    public InspectionStatus getStatus() { return status; }
    public void setStatus(InspectionStatus status) { this.status = status; }

    public User getReviewedBy() { return reviewedBy; }
    public void setReviewedBy(User reviewedBy) { this.reviewedBy = reviewedBy; }

    public LocalDateTime getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(LocalDateTime reviewedAt) { this.reviewedAt = reviewedAt; }

    public Long getShiftId() { return shiftId; }
    public void setShiftId(Long shiftId) { this.shiftId = shiftId; }

    public Boolean getMatchesAssignedVehicle() { return matchesAssignedVehicle; }
    public void setMatchesAssignedVehicle(Boolean matchesAssignedVehicle) { this.matchesAssignedVehicle = matchesAssignedVehicle; }

    public FuelLevel getFuelLevel() { return fuelLevel; }
    public void setFuelLevel(FuelLevel fuelLevel) { this.fuelLevel = fuelLevel; }

    public Boolean getSacksInside() { return sacksInside; }
    public void setSacksInside(Boolean sacksInside) { this.sacksInside = sacksInside; }

    public Boolean getSacksReturned() { return sacksReturned; }
    public void setSacksReturned(Boolean sacksReturned) { this.sacksReturned = sacksReturned; }

    public Long getPreviousInspectionId() { return previousInspectionId; }
    public void setPreviousInspectionId(Long previousInspectionId) { this.previousInspectionId = previousInspectionId; }
}