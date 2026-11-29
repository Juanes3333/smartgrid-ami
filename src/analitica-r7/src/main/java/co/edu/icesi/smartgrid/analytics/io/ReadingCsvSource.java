package co.edu.icesi.smartgrid.analytics.io;

import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import co.edu.icesi.smartgrid.analytics.domain.DataQualityReport;
import co.edu.icesi.smartgrid.analytics.domain.MeterReading;

import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/**
 * Lee lecturas desde archivos CSV (o .csv.gz) línea a línea, sin cargar archivos completos en memoria.
 *
 * <p>Los nombres de columna vienen de la configuración (PENDIENTE: confirmar con el dataset real). Los
 * archivos se procesan en el orden recibido; {@link ReadingFiles} los ordena por ruta, asumiendo que el
 * nombre refleja el orden temporal (PENDIENTE de verificar en 205m05).
 */
public final class ReadingCsvSource {

    public record Columns(String device, String timestamp, String energy) {
    }

    private final char delimiter;
    private final boolean hasHeader;
    private final Columns columns;
    private final int[] fixedIndexes; // si no hay encabezado: índices 0-based device, timestamp, energy
    private final TimestampParser timestamps;
    private final double energyToKwh;
    private final long maxRows;
    private final DataQualityReport quality;

    private long rowsRead;
    private long bytesRead;
    private int filesRead;

    public ReadingCsvSource(char delimiter, boolean hasHeader, Columns columns, int[] fixedIndexes,
                            TimestampParser timestamps, double energyToKwh, long maxRows,
                            DataQualityReport quality) {
        this.delimiter = delimiter;
        this.hasHeader = hasHeader;
        this.columns = columns;
        this.fixedIndexes = fixedIndexes;
        this.timestamps = timestamps;
        this.energyToKwh = energyToKwh;
        this.maxRows = maxRows <= 0 ? Long.MAX_VALUE : maxRows;
        this.quality = quality;
    }

    public void stream(List<Path> files, Consumer<MeterReading> sink) throws IOException {
        for (Path f : files) {
            if (rowsRead >= maxRows) return;
            streamFile(f, sink);
            filesRead++;
            bytesRead += Files.size(f);
        }
    }

    private void streamFile(Path file, Consumer<MeterReading> sink) throws IOException {
        try (BufferedReader in = open(file)) {
            int[] idx;
            long lineNo = 0;
            if (hasHeader) {
                String header = in.readLine();
                if (header == null) return;
                idx = headerIndexes(header, file);
                lineNo = 1;
            } else {
                idx = fixedIndexes;
            }
            readLines(in, file, idx, lineNo, sink);
        }
    }

    /**
     * Lee solo las líneas del rango de bytes [start, end) de un archivo sin comprimir; {@code start} debe ser
     * el inicio de una línea (ver {@link MonthOffsetIndex}). El encabezado, si existe, se lee del inicio del
     * archivo para ubicar las columnas. Es la lectura de una partición (un mes) en el histórico distribuido.
     */
    public void streamRange(Path file, long start, long end, Consumer<MeterReading> sink) throws IOException {
        if (file.getFileName().toString().endsWith(".gz")) {
            throw new IllegalArgumentException("La lectura por rango de bytes no admite .gz: " + file);
        }
        int[] idx = fixedIndexes;
        if (hasHeader) {
            try (BufferedReader h = open(file)) {
                String header = h.readLine();
                if (header == null) return;
                idx = headerIndexes(header, file);
            }
        }
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            ch.position(start);
            InputStream limited = new LimitedInputStream(Channels.newInputStream(ch), end - start);
            try (BufferedReader in = new BufferedReader(new InputStreamReader(limited, StandardCharsets.UTF_8), 1 << 20)) {
                readLines(in, file, idx, -1, sink);
            }
        }
        bytesRead += end - start;
    }

    private int[] headerIndexes(String header, Path file) {
        List<String> h = CsvRow.split(CsvRow.stripBom(header), delimiter);
        return new int[]{indexOf(h, columns.device(), file), indexOf(h, columns.timestamp(), file),
                indexOf(h, columns.energy(), file)};
    }

    /** {@code lineNo} negativo: rango de bytes, sin número de línea absoluto (se informa la posición relativa). */
    private void readLines(BufferedReader in, Path file, int[] idx, long lineNo, Consumer<MeterReading> sink)
            throws IOException {
        int iDev = idx[0], iTs = idx[1], iEn = idx[2];
        int needed = Math.max(iDev, Math.max(iTs, iEn));
        String line;
        while ((line = in.readLine()) != null && rowsRead < maxRows) {
            lineNo++;
            if (line.isBlank()) continue;
            rowsRead++;
            List<String> cells = CsvRow.split(line, delimiter);
            if (cells.size() <= needed) {
                quality.record(AnomalyType.UNPARSEABLE_ROW, file.getFileName() + ":" + lineNo + " columnas=" + cells.size());
                continue;
            }
            String energyText = cells.get(iEn);
            if (energyText.isEmpty() || energyText.equalsIgnoreCase("null") || energyText.equalsIgnoreCase("nan")) {
                quality.record(AnomalyType.INVALID_ENERGY_VALUE, file.getFileName() + ":" + lineNo + " energia vacía/nula");
                continue;
            }
            try {
                sink.accept(new MeterReading(cells.get(iDev), timestamps.parse(cells.get(iTs)),
                        Double.parseDouble(energyText) * energyToKwh));
            } catch (RuntimeException e) {
                quality.record(AnomalyType.UNPARSEABLE_ROW, file.getFileName() + ":" + lineNo + " " + e.getMessage());
            }
        }
    }

    /** Corta la lectura al llegar al final del rango. */
    private static final class LimitedInputStream extends FilterInputStream {
        private long remaining;

        LimitedInputStream(InputStream in, long limit) {
            super(in);
            this.remaining = limit;
        }

        @Override
        public int read() throws IOException {
            if (remaining <= 0) return -1;
            int b = super.read();
            if (b >= 0) remaining--;
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) return -1;
            int n = super.read(b, off, (int) Math.min(len, remaining));
            if (n > 0) remaining -= n;
            return n;
        }
    }

    private static BufferedReader open(Path file) throws IOException {
        InputStream raw = Files.newInputStream(file);
        if (file.getFileName().toString().endsWith(".gz")) raw = new GZIPInputStream(raw, 1 << 16);
        return new BufferedReader(new InputStreamReader(raw, StandardCharsets.UTF_8), 1 << 20);
    }

    private static int indexOf(List<String> header, String col, Path file) {
        int i = header.indexOf(col);
        if (i < 0) {
            throw new IllegalArgumentException("Columna '" + col + "' no existe en " + file + ". Encabezado: " + header);
        }
        return i;
    }

    public long rowsRead() {
        return rowsRead;
    }

    public long bytesRead() {
        return bytesRead;
    }

    public int filesRead() {
        return filesRead;
    }
}
