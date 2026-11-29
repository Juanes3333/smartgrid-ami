package co.edu.icesi.smartgrid.distributed.analytics;
import java.util.Optional;
/** Implemented by the R7 coordinator adapter in a later step. No transport yet. */
public interface AnalysisCoordinatorPort {
    AnalysisStatus start(int year);
    Optional<AnalysisStatus> status(String analysisId);
}
