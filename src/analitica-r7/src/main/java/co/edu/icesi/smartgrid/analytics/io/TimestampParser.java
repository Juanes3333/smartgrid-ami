package co.edu.icesi.smartgrid.analytics.io;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Convierte el texto de la marca de tiempo a {@link Instant}. El formato real del dataset está PENDIENTE;
 * se elige por configuración:
 * <ul>
 *   <li>{@code ISO}: ISO-8601 con o sin zona ("2025-01-01T00:15:00Z", "2025-01-01 00:15:00", ...).
 *       Sin zona, se interpreta en {@code zone}.</li>
 *   <li>{@code EPOCH_SECONDS} / {@code EPOCH_MILLIS}.</li>
 *   <li>{@code pattern:<patrón DateTimeFormatter>} para formatos locales, interpretados en {@code zone}.</li>
 * </ul>
 */
public final class TimestampParser {

    private enum Mode { ISO, EPOCH_SECONDS, EPOCH_MILLIS, PATTERN }

    private final Mode mode;
    private final DateTimeFormatter pattern;
    private final ZoneId zone;

    public TimestampParser(String format, ZoneId zone) {
        this.zone = zone;
        if (format == null || format.isBlank() || format.equalsIgnoreCase("ISO")) {
            mode = Mode.ISO;
            pattern = null;
        } else if (format.equalsIgnoreCase("EPOCH_SECONDS")) {
            mode = Mode.EPOCH_SECONDS;
            pattern = null;
        } else if (format.equalsIgnoreCase("EPOCH_MILLIS")) {
            mode = Mode.EPOCH_MILLIS;
            pattern = null;
        } else if (format.startsWith("pattern:")) {
            mode = Mode.PATTERN;
            pattern = DateTimeFormatter.ofPattern(format.substring("pattern:".length()));
        } else {
            throw new IllegalArgumentException("Formato de timestamp no soportado: " + format);
        }
    }

    /** @throws RuntimeException si el texto no es válido (el llamador lo cuenta como fila no interpretable). */
    public Instant parse(String text) {
        // Caché de un elemento: en archivos ordenados por tiempo, filas consecutivas suelen compartir timestamp.
        if (text.equals(lastText)) return lastInstant;
        Instant parsed = doParse(text);
        lastText = text;
        lastInstant = parsed;
        return parsed;
    }

    private String lastText;
    private Instant lastInstant;

    private Instant doParse(String text) {
        String s = text.trim();
        switch (mode) {
            case EPOCH_SECONDS:
                return Instant.ofEpochSecond(Long.parseLong(s));
            case EPOCH_MILLIS:
                return Instant.ofEpochMilli(Long.parseLong(s));
            case PATTERN:
                return LocalDateTime.parse(s, pattern).atZone(zone).toInstant();
            default:
                Instant fast = fastLocal(s);
                if (fast != null) return fast;
                String iso =s.length() > 10 && s.charAt(10) == ' ' ? s.substring(0, 10) + 'T' + s.substring(11) : s;
                if (iso.endsWith("Z") || hasOffset(iso)) {
                    return OffsetDateTime.parse(iso).toInstant();
                }
                return LocalDateTime.parse(iso).atZone(zone).toInstant();
        }
    }

    private long cachedDay = Long.MIN_VALUE;
    private String cachedDate;
    private long cachedDayStartEpoch;

    /**
     * Ruta rápida para "yyyy-MM-dd HH:mm:ss" / "yyyy-MM-ddTHH:mm:ss" sin zona (formato del dataset real):
     * evita el parser genérico y reutiliza el inicio del día ya calculado. Devuelve null si no aplica.
     */
    private Instant fastLocal(String s) {
        if (s.length() != 19 || s.charAt(4) != '-' || s.charAt(7) != '-' || (s.charAt(10) != ' ' && s.charAt(10) != 'T')
                || s.charAt(13) != ':' || s.charAt(16) != ':') {
            return null;
        }
        int h = d2(s, 11), mi = d2(s, 14), se = d2(s, 17);
        if (h < 0 || mi < 0 || se < 0 || h > 23 || mi > 59 || se > 59) return null;
        if (!s.regionMatches(0, cachedDate == null ? "" : cachedDate, 0, 10)) {
            java.time.LocalDate d = java.time.LocalDate.parse(s.substring(0, 10));
            cachedDate = s.substring(0, 10);
            cachedDay = d.toEpochDay();
            cachedDayStartEpoch = d.atStartOfDay(zone).toEpochSecond();
        }
        // Válido mientras la zona no tenga cambios de hora dentro del día (UTC, America/Bogota).
        if (!zone.getRules().isFixedOffset() && cachedDay != Long.MIN_VALUE) {
            return LocalDateTime.of(java.time.LocalDate.ofEpochDay(cachedDay), java.time.LocalTime.of(h, mi, se))
                    .atZone(zone).toInstant();
        }
        return Instant.ofEpochSecond(cachedDayStartEpoch + h * 3600L + mi * 60L + se);
    }

    private static int d2(String s, int i) {
        char a = s.charAt(i), b = s.charAt(i + 1);
        if (a < '0' || a > '9' || b < '0' || b > '9') return -1;
        return (a - '0') * 10 + (b - '0');
    }

    private static boolean hasOffset(String iso) {
        int t = iso.indexOf('T');
        if (t < 0) return false;
        String time = iso.substring(t);
        return time.indexOf('+') >= 0 || time.indexOf('-') >= 0;
    }
}
