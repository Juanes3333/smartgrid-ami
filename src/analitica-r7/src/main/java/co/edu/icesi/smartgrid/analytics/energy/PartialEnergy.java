package co.edu.icesi.smartgrid.analytics.energy;

import java.time.Instant;
import java.time.YearMonth;
import java.util.Collections;
import java.util.Map;
import java.util.SortedMap;

/**
 * Resultado parcial de procesar una partición de lecturas (por ejemplo, un mes): lo que produce cada
 * worker del histórico distribuido (P09 Coordinator-Worker) y lo que une {@link PartialEnergyMerger}.
 *
 * <p>Para un contador acumulado, la energía del intervalo entre la última lectura de una partición y la
 * primera de la siguiente no la puede calcular ningún worker por sí solo; por eso cada segmento guarda su
 * primera y última lectura aceptada.
 */
public record PartialEnergy(Map<String, DeviceSegment> devices, long acceptedReadings) {

    public PartialEnergy {
        devices = Collections.unmodifiableMap(devices);
    }

    /** Lecturas de un dispositivo dentro de la partición. {@code monthly}: kWh de los intervalos internos. */
    public record DeviceSegment(Instant firstTs, double firstValue,
                                Instant lastTs, double lastValue,
                                long readings,
                                SortedMap<YearMonth, Double> monthly) {
    }
}
