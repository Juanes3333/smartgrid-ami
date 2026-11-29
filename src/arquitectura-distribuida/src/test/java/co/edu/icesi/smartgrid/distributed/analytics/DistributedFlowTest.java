package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.app.R7AnalysisRunner;
import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Flujo distribuido completo SIN broker: coordinador → JSON de tarea → worker → JSON de resultado →
 * agregador, con resultados desordenados, uno repetido y uno de otro análisis. Debe escribir los mismos
 * archivos, byte a byte, que el análisis secuencial. Datos SINTÉTICOS generados en la prueba, ordenados
 * mes → dispositivo → tiempo como el dataset real, con un reinicio de contador, un hueco de un mes y un
 * dispositivo fuera de la topología (para que viajen conteos y ejemplos de calidad).
 */
class DistributedFlowTest {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String[] FILES = {"transformer_monthly.csv", "circuit_monthly.csv",
            "transformer_summary.csv", "circuit_summary.csv", "data_quality.txt"};

    @TempDir
    Path dir;

    @Test
    void distributedThroughJsonEqualsSequential() throws Exception {
        writeTopology(dir.resolve("topology.csv"));
        writeReadings(dir.resolve("telemetria.csv"));
        AnalysisConfig seqCfg = AnalysisConfig.from(props("out-seq"), dir);
        AnalysisConfig distCfg = AnalysisConfig.from(props("out-dist"), dir);

        EnergyLossAnalysisService.Result seq = new EnergyLossAnalysisService().run(seqCfg, null);
        R7AnalysisRunner.writeResults(seqCfg, dir.resolve("seq.properties"), seq, "sequential", "test", Map.of(),
                Instant.now(), 0, 0, 0);

        EnergyAnalysisCoordinator.Plan plan = new EnergyAnalysisCoordinator(distCfg).plan();
        assertEquals(4, plan.tasks().size());
        EnergyAnalysisWorker worker = new EnergyAnalysisWorker(distCfg);
        List<byte[]> results = new ArrayList<>();
        for (byte[] task : plan.messages()) results.add(worker.handle(task).resultJson());
        results.add(results.get(1));                       // entrega repetida
        Collections.shuffle(results, new Random(7));       // llegan en cualquier orden

        ResultAggregator agg = new ResultAggregator(plan.analysisId(), distCfg, plan.tasks());
        assertEquals(ResultAggregator.Outcome.OTHER_ANALYSIS, agg.accept(otherAnalysis(results.get(0))));
        int accepted = 0, dup = 0;
        for (byte[] r : results) {
            switch (agg.accept(r)) {
                case ACCEPTED -> accepted++;
                case DUPLICATE -> dup++;
                default -> throw new AssertionError();
            }
        }
        assertEquals(4, accepted);
        assertEquals(1, dup);
        assertTrue(agg.isComplete());

        EnergyLossAnalysisService.Result dist = new EnergyLossAnalysisService().analyzeMerged(distCfg, agg.merge());
        R7AnalysisRunner.writeResults(distCfg, dir.resolve("dist.properties"), dist, "distributed", "test", Map.of(),
                Instant.now(), 0, 0, 0);

        for (String f : FILES) {
            assertArrayEquals(Files.readAllBytes(dir.resolve("out-seq").resolve(f)),
                    Files.readAllBytes(dir.resolve("out-dist").resolve(f)), f);
        }
        // Los casos de calidad ocurrieron de verdad y llegaron por JSON con sus ejemplos.
        assertTrue(dist.quality().count(AnomalyType.COUNTER_DECREASE) > 0);
        assertFalse(dist.quality().samples(AnomalyType.COUNTER_DECREASE).isEmpty());
        assertTrue(dist.quality().count(AnomalyType.LONG_GAP) > 0);
        assertTrue(dist.quality().count(AnomalyType.DEVICE_NOT_IN_TOPOLOGY) > 0);
    }

    @Test
    void workerRejectsFilesOutsideItsConfiguration() throws Exception {
        writeTopology(dir.resolve("topology.csv"));
        writeReadings(dir.resolve("telemetria.csv"));
        AnalysisConfig cfg = AnalysisConfig.from(props("out"), dir);
        EnergyAnalysisWorker worker = new EnergyAnalysisWorker(cfg);
        byte[] task = ("{\"analysisId\":\"a\",\"taskId\":\"2025-01@x\",\"month\":\"2025-01\",\"file\":\""
                + dir.resolve("topology.csv").toString().replace("\\", "\\\\")
                + "\",\"startByte\":0,\"endByte\":10}").getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> worker.handle(task));
    }

    private static byte[] otherAnalysis(byte[] result) {
        String s = new String(result, StandardCharsets.UTF_8);
        return s.replaceFirst("\"analysisId\":\"[^\"]+\"", "\"analysisId\":\"otro\"").getBytes(StandardCharsets.UTF_8);
    }

    private static void writeTopology(Path f) throws Exception {
        Files.writeString(f, String.join("\n",
                "meter_id,transformer_id,circuit_id,device_type",
                "MAC1,T1,C1,MACRO", "m1,T1,C1,SMART", "m2,T1,C1,SMART",
                "MAC2,T2,C1,MACRO", "m3,T2,C1,SMART",
                "MAC3,T3,C2,MACRO", "m4,T3,C2,SMART", ""));
    }

    private static void writeReadings(Path file) throws Exception {
        String[] devices = {"MAC1", "m1", "m2", "MAC2", "m3", "MAC3", "m4", "x9"};
        int[] stepHours = {2, 2, 3, 2, 5, 2, 7, 4};
        Random rnd = new Random(42);
        boolean reset = false;
        double[] counter = new double[devices.length];
        LocalDateTime[] next = new LocalDateTime[devices.length];
        for (int d = 0; d < devices.length; d++) {
            counter[d] = 1000 + 100 * d;
            next[d] = LocalDateTime.of(2025, 1, 1, d % 4, 0);
        }
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write("meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento\n");
            for (int mi = 1; mi <= 4; mi++) {
                YearMonth m = YearMonth.of(2025, mi);
                LocalDateTime end = m.plusMonths(1).atDay(1).atStartOfDay();
                for (int d = 0; d < devices.length; d++) {
                    boolean absent = devices[d].equals("m2") && mi == 2;
                    while (next[d].isBefore(end)) {
                        double inc = devices[d].startsWith("MAC") ? 3 + rnd.nextDouble() * 2 : 0.5 + rnd.nextDouble();
                        counter[d] += inc * stepHours[d];
                        if (devices[d].equals("m3") && !reset && !next[d].isBefore(LocalDateTime.of(2025, 3, 10, 0, 0))) {
                            counter[d] = 5;
                            reset = true;
                        }
                        if (!absent) {
                            w.write(String.format(Locale.ROOT, "%s,T,%s,120.0,1.000,%.2f,NORMAL%n",
                                    devices[d], next[d].format(TS), counter[d]));
                        }
                        next[d] = next[d].plusHours(stepHours[d]);
                    }
                }
            }
        }
    }

    private static Properties props(String out) {
        Properties p = new Properties();
        p.setProperty("readings.paths", "telemetria.csv");
        p.setProperty("readings.column.device", "meter_id");
        p.setProperty("readings.column.timestamp", "timestamp");
        p.setProperty("readings.column.energy", "energia_acumulada_kwh");
        p.setProperty("readings.energy.unit", "KWH");
        p.setProperty("readings.energy.semantics", "CUMULATIVE");
        p.setProperty("readings.counter.decrease", "SKIP_INTERVAL");
        p.setProperty("readings.timestamp.format", "ISO");
        p.setProperty("readings.maxGap", "PT12H");
        p.setProperty("time.zone", "UTC");
        p.setProperty("topology.relations", "smart,macro,trafo");
        for (String[] r : new String[][]{{"smart", "METER_TO_TRANSFORMER", "SMART"}, {"macro", "MACRO_TO_TRANSFORMER", "MACRO"}}) {
            p.setProperty("topology." + r[0] + ".file", "topology.csv");
            p.setProperty("topology." + r[0] + ".kind", r[1]);
            p.setProperty("topology." + r[0] + ".column.child", "meter_id");
            p.setProperty("topology." + r[0] + ".column.parent", "transformer_id");
            p.setProperty("topology." + r[0] + ".filter.column", "device_type");
            p.setProperty("topology." + r[0] + ".filter.value", r[2]);
        }
        p.setProperty("topology.trafo.file", "topology.csv");
        p.setProperty("topology.trafo.kind", "TRANSFORMER_TO_CIRCUIT");
        p.setProperty("topology.trafo.column.child", "transformer_id");
        p.setProperty("topology.trafo.column.parent", "circuit_id");
        p.setProperty("criticality.thresholdPct", "30"); // SOLO PRUEBA
        p.setProperty("output.dir", out);
        return p;
    }
}
