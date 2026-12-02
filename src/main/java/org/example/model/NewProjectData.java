package org.example.model;

import java.time.LocalDate;

/**
 * Daten für ein neues Projekt.
 * shipTypeId und status sind optional (null = noch nicht bekannt).
 */
public record NewProjectData(
        Integer shipyardId,
        Integer shipTypeId,
        String shipName,
        String status,
        Double lengthM,
        Double widthM,
        Double volumeGt,
        Double areaSqm,
        Double cableCalculatedKm,
        Double cableOfferKm,
        Double cableActualKm,
        boolean ringCableIncluded,
        LocalDate offerDate,
        LocalDate orderDate,
        LocalDate constructionStart,
        LocalDate constructionEndPlanned,
        LocalDate constructionEndActual
) {
}
