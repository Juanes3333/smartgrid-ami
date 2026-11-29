package co.edu.icesi.smartgrid.distributed.analytics;
/** Wire contract proposal. File access must be checked against the configured local dataset. */
public record AnalysisTask(String analysisId,String taskId,String month,String file,long startByte,long endByte) {}
