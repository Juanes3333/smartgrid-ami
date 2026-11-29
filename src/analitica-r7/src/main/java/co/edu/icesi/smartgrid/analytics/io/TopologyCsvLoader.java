package co.edu.icesi.smartgrid.analytics.io;

import co.edu.icesi.smartgrid.analytics.balance.GridTopology;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Carga relaciones de topología desde CSV con encabezado.
 *
 * <p>Como aún no se conoce la forma de los CSV de topología (PENDIENTE), cada relación se declara en la
 * configuración: archivo, tipo, columna hijo, columna padre y, opcionalmente, un filtro columna=valor
 * (p. ej. para separar macromedidores de medidores si vienen en el mismo archivo). Un mismo archivo puede
 * declararse en varias relaciones.
 */
public final class TopologyCsvLoader {

    public enum Kind { METER_TO_TRANSFORMER, MACRO_TO_TRANSFORMER, TRANSFORMER_TO_CIRCUIT }

    public record Relation(Path file, Kind kind, char delimiter, String childColumn, String parentColumn,
                           String filterColumn, String filterValue) {
    }

    /** @return filas omitidas (vacías o incompletas) */
    public long load(Relation r, GridTopology topology) throws IOException {
        long skipped = 0;
        try (BufferedReader in = Files.newBufferedReader(r.file(), StandardCharsets.UTF_8)) {
            String header = in.readLine();
            if (header == null) return 0;
            List<String> h = CsvRow.split(CsvRow.stripBom(header), r.delimiter());
            int ic = col(h, r.childColumn(), r.file());
            int ip = col(h, r.parentColumn(), r.file());
            int iff = r.filterColumn() == null ? -1 : col(h, r.filterColumn(), r.file());
            String line;
            while ((line = in.readLine()) != null) {
                if (line.isBlank()) continue;
                List<String> c = CsvRow.split(line, r.delimiter());
                if (c.size() <= Math.max(Math.max(ic, ip), iff)) {
                    skipped++;
                    continue;
                }
                if (iff >= 0 && !c.get(iff).equals(r.filterValue())) continue;
                String child = c.get(ic), parent = c.get(ip);
                if (child.isEmpty() || parent.isEmpty()) {
                    skipped++;
                    continue;
                }
                switch (r.kind()) {
                    case METER_TO_TRANSFORMER -> topology.addSmartMeter(child, parent);
                    case MACRO_TO_TRANSFORMER -> topology.addMacroMeter(child, parent);
                    case TRANSFORMER_TO_CIRCUIT -> topology.addTransformerToCircuit(child, parent);
                }
            }
        }
        return skipped;
    }

    private static int col(List<String> h, String name, Path file) {
        int i = h.indexOf(name);
        if (i < 0) throw new IllegalArgumentException("Columna '" + name + "' no existe en " + file + ". Encabezado: " + h);
        return i;
    }
}
