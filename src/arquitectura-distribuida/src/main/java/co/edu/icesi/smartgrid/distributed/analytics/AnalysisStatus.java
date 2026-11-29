package co.edu.icesi.smartgrid.distributed.analytics;
public record AnalysisStatus(String analysisId, State status,int completedTasks,int totalTasks,String error) {
    public enum State {QUEUED,RUNNING,COMPLETED,FAILED}
}
