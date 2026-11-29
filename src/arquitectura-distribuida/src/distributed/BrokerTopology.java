package co.edu.icesi.smartgrid.distributed;
/** Shared names for the planned AMQP adapters. */
public final class BrokerTopology {
    private BrokerTopology(){}
    public static final String EXCHANGE="AMIExchange", TELEMETRY="TelemetryQueue", CRITICAL="CriticalEventQueue", FIELD="FieldReportQueue", TASK="AnalyticsTaskQueue", RESULT="AnalyticsResultQueue", DEAD="DeadLetterQueue";
    public static final String TELEMETRY_KEY="telemetry.normal", CRITICAL_KEY="telemetry.critical", FIELD_KEY="field.report", TASK_KEY="analytics.task", RESULT_KEY="analytics.result", DEAD_KEY="dead";
}
