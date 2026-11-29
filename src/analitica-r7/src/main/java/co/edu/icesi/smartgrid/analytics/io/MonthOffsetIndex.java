package co.edu.icesi.smartgrid.analytics.io;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ubica, por búsqueda binaria sobre los bytes del archivo, dónde empieza y termina cada mes en un CSV
 * <b>ordenado por mes</b>. Así cada worker lee solo su tramo, sin recorrer los 47 GB.
 *
 * <p>Supuesto verificado en el dataset de 205m05 (docs/r7/DATASET_ANALYSIS.md): {@code telemetria_ami_piloto.csv}
 * está ordenado mes → dispositivo → tiempo. Dentro de un mes el timestamp no es monótono (se repite por
 * dispositivo), pero el mes sí lo es, y eso basta para la búsqueda. Si el archivo no cumpliera el orden,
 * el worker cuenta las filas fuera de su mes como {@code OUTSIDE_PARTITION}.
 *
 * <p>Cuesta unas 40 lecturas de línea por mes, sin importar el tamaño del archivo.
 */
public final class MonthOffsetIndex {

    /** Rango de bytes [start, end) del mes; start es inicio de línea. Vacío si start == end. */
    public record Range(YearMonth month, long start, long end) {
        public long length() {
            return end - start;
        }
    }

    private final Path file;
    private final char delimiter;
    private final int timestampColumn;
    private final TimestampParser parser;
    private final ZoneId zone;

    public MonthOffsetIndex(Path file, char delimiter, int timestampColumn, TimestampParser parser, ZoneId zone) {
        this.file = file;
        this.delimiter = delimiter;
        this.timestampColumn = timestampColumn;
        this.parser = parser;
        this.zone = zone;
    }

    /** Resuelve la columna de timestamp por nombre a partir del encabezado. */
    public static int timestampColumnFromHeader(Path file, char delimiter, String column) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            String header = readLine(raf);
            List<String> h = CsvRow.split(CsvRow.stripBom(header == null ? "" : header), delimiter);
            int i = h.indexOf(column);
            if (i < 0) throw new IllegalArgumentException("Columna '" + column + "' no existe en " + file + ": " + h);
            return i;
        }
    }

    /** Rangos de los meses pedidos, en el orden recibido. */
    public Map<YearMonth, Range> ranges(List<YearMonth> months, boolean hasHeader) throws IOException {
        Map<YearMonth, Range> out = new LinkedHashMap<>();
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long dataStart = 0;
            if (hasHeader) {
                readLine(raf);
                dataStart = raf.getFilePointer();
            }
            for (YearMonth m : months) {
                long s = firstLineAtOrAfter(raf, dataStart, m);
                long e = firstLineAtOrAfter(raf, dataStart, m.plusMonths(1));
                out.put(m, new Range(m, s, Math.max(s, e)));
            }
        }
        return out;
    }

    /** Meses de la primera y la última fila de datos, en orden; lista vacía si no hay datos. */
    public List<YearMonth> monthSpan(boolean hasHeader) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long dataStart = 0;
            if (hasHeader) {
                readLine(raf);
                dataStart = raf.getFilePointer();
            }
            long size = raf.length();
            if (dataStart >= size) return List.of();
            YearMonth first = monthAt(raf, dataStart);
            // Retrocede desde el final hasta el inicio de la última línea no vacía.
            long end = size;
            while (end > dataStart) {
                raf.seek(end - 1);
                int b = raf.read();
                if (b == '\n' || b == '\r') end--;
                else break;
            }
            long ls = end - 1;
            while (ls > dataStart) {
                raf.seek(ls - 1);
                if (raf.read() == '\n') break;
                ls--;
            }
            YearMonth last = monthAt(raf, ls);
            java.util.List<YearMonth> out = new java.util.ArrayList<>();
            for (YearMonth m = first; !m.isAfter(last); m = m.plusMonths(1)) out.add(m);
            return out;
        }
    }

    private long firstLineAtOrAfter(RandomAccessFile raf, long dataStart, YearMonth target) throws IOException {
        long size = raf.length();
        long lo = dataStart, hi = size;
        while (lo < hi) {
            long mid = (lo + hi) >>> 1;
            long ls = nextLineStart(raf, dataStart, mid);
            if (ls >= size || monthAt(raf, ls).compareTo(target) >= 0) hi = mid;
            else lo = mid + 1;
        }
        return nextLineStart(raf, dataStart, lo);
    }

    /** Inicio de la primera línea que empieza en una posición mayor o igual a {@code o}. */
    private static long nextLineStart(RandomAccessFile raf, long dataStart, long o) throws IOException {
        if (o <= dataStart) return dataStart;
        raf.seek(o - 1);
        int b;
        while ((b = raf.read()) != -1 && b != '\n') {
            // avanzar hasta el fin de la línea anterior
        }
        return raf.getFilePointer();
    }

    private YearMonth monthAt(RandomAccessFile raf, long lineStart) throws IOException {
        raf.seek(lineStart);
        String line = readLine(raf);
        List<String> cells = CsvRow.split(line, delimiter);
        if (cells.size() <= timestampColumn) {
            throw new IOException("Línea sin timestamp en el byte " + lineStart + " de " + file + ": " + line);
        }
        return YearMonth.from(parser.parse(cells.get(timestampColumn)).atZone(zone));
    }

    /** Lee una línea UTF-8 sin el fin de línea. */
    private static String readLine(RandomAccessFile raf) throws IOException {
        java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream(160);
        int b;
        while ((b = raf.read()) != -1 && b != '\n') buf.write(b);
        if (b == -1 && buf.size() == 0) return null;
        String s = buf.toString(StandardCharsets.UTF_8);
        return s.endsWith("\r") ? s.substring(0, s.length() - 1) : s;
    }
}
