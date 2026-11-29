package co.edu.icesi.smartgrid.analytics.distributed;

import java.nio.file.Path;
import java.time.YearMonth;

/**
 * Tarea de análisis histórico: un mes de un archivo de lecturas, como rango de bytes [startByte, endByte).
 * Es el contenido de cada mensaje de {@code AnalyticsTaskQueue} en el Deployment (P09 Coordinator-Worker).
 *
 * <p>PROVISIONAL: el formato JSON del mensaje lo acuerdan Persona 2 y Persona 3. Esta clase solo fija qué
 * datos necesita el worker para procesar la partición.
 */
public record MonthPartitionTask(String taskId, YearMonth month, Path file, long startByte, long endByte) {

    public static String idFor(YearMonth month, Path file) {
        return month + "@" + file.getFileName();
    }
}
