package com.company.flota.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Devolución del vehículo al acabar el turno: kilómetros finales, los daños observados (si los hay) y si el conductor
 * ha entregado las sacas en la base (se responde siempre; es informativo y no cambia el estado de la furgoneta).
 * Quién devuelve, cuándo y el estado resultante los decide el servidor.
 */
public record VehicleReturnRequest(
        @NotNull(message = "Los kilómetros son obligatorios")
        @Min(value = 0, message = "Los kilómetros no pueden ser negativos")
        Integer kilometers,

        @Size(max = 2000, message = "La descripción de los daños no puede superar los 2000 caracteres")
        String damagesReported,

        @NotNull(message = "Debe indicar si ha entregado las sacas")
        Boolean sacksReturned
) {}
