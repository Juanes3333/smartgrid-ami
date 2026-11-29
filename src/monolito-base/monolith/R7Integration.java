package co.edu.icesi.smartgrid.monolith;
import java.nio.file.Path;
import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
public final class R7Integration {
    public EnergyLossAnalysisService.Result run(Path config) throws Exception {
        return new EnergyLossAnalysisService().run(AnalysisConfig.load(config), rows -> System.out.println("R7 filas: " + rows));
    }
}
