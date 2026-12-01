package com.company.nopar.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Un recordatorio push ya enviado (V17). La restricción única (tipo, turno o parte, día de trabajo) impide enviar el
 * mismo dos veces aunque el job corra dos veces seguidas, tras un reinicio o en dos instancias a la vez.
 */
@Entity
@Table(name = "reminders_sent")
@Getter
@Setter
@NoArgsConstructor
public class ReminderSent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Kind kind;

    /** El turno (MISSING_INSPECTION) o el parte (UNRETURNED_VEHICLE) al que se refiere; 0 en el resumen diario. */
    @Column(name = "ref_id", nullable = false)
    private Long refId;

    @Column(name = "work_date", nullable = false)
    private LocalDate workDate;

    @Column(name = "sent_at", nullable = false)
    private LocalDateTime sentAt;

    public enum Kind {
        /** Al conductor que no ha hecho el parte de hoy. */
        MISSING_INSPECTION,
        /** Al conductor que no ha devuelto la furgoneta. */
        UNRETURNED_VEHICLE,
        /** A los encargados y administradores: un único resumen al día de las furgonetas sin devolver. */
        UNRETURNED_SUMMARY
    }

    public ReminderSent(Kind kind, Long refId, LocalDate workDate, LocalDateTime sentAt) {
        this.kind = kind;
        this.refId = refId;
        this.workDate = workDate;
        this.sentAt = sentAt;
    }
}
