package co.edu.icesi.smartgrid.monolith;
import java.nio.file.Path;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.app.R7AnalysisRunner;
/**
 * Análisis histórico R7 dentro del monolito: invocación directa y síncrona, una sola pasada secuencial,
 * sin colas ni paralelismo. Escribe los CSV de resultados, data_quality.txt y run_metadata.properties
 * (tiempos, CPU, heap) en el output.dir de la configuración.
 */
public final class R7Integration {
    public EnergyLossAnalysisService.Result run(Path config) throws Exception {
        return R7AnalysisRunner.run(config, false, "monolito-base (MonolithMain r7)");
    }
}
