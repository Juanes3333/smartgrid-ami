package co.edu.icesi.smartgrid.analytics.domain;

import java.time.Instant;

/**
 * Una lectura de energía de un dispositivo (smart meter o macromedidor).
 *
 * <p>PROVISIONAL: modelo interno derivado de los campos R12 citados en el PDF
 * (meter_id, timestamp, cumulative_kwh). Los nombres reales de las columnas del dataset
 * se resuelven en la capa io mediante configuración, no aquí.
 *
 * @param deviceId  identificador del dispositivo (meter_id en R12)
 * @param timestamp instante de la lectura
 * @param kwh       valor en kWh; su semántica (acumulado o por intervalo) la define
 *                  {@link EnergySemantics}
 */
public record MeterReading(String deviceId, Instant timestamp, double kwh) {
}
