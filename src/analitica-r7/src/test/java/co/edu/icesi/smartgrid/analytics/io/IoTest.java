package co.edu.icesi.smartgrid.analytics.io;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class IoTest {

    @Test
    void splitsPlainAndQuotedLines() {
        assertEquals(List.of("a", "b", "", "d"), CsvRow.split("a,b,,d", ','));
        assertEquals(List.of("a,1", "b\"x", "c"), CsvRow.split("\"a,1\",\"b\"\"x\",c", ','));
        assertEquals(List.of("a", "b"), CsvRow.split("a;b", ';'));
        assertEquals("x", CsvRow.stripBom("﻿x"));
    }

    @Test
    void parsesIsoVariants() {
        TimestampParser p = new TimestampParser("ISO", ZoneId.of("America/Bogota"));
        Instant expected = Instant.parse("2025-01-01T05:15:00Z");
        assertEquals(expected, p.parse("2025-01-01T00:15:00"));
        assertEquals(expected, p.parse("2025-01-01 00:15:00"));
        assertEquals(expected, p.parse("2025-01-01T05:15:00Z"));
        assertEquals(expected, p.parse("2025-01-01T00:15:00-05:00"));
    }

    @Test
    void parsesEpochAndPattern() {
        assertEquals(Instant.ofEpochSecond(1735689600L),
                new TimestampParser("EPOCH_SECONDS", ZoneOffset.UTC).parse("1735689600"));
        assertEquals(Instant.ofEpochMilli(1735689600123L),
                new TimestampParser("EPOCH_MILLIS", ZoneOffset.UTC).parse("1735689600123"));
        assertEquals(Instant.parse("2025-03-02T10:00:00Z"),
                new TimestampParser("pattern:dd/MM/yyyy HH:mm", ZoneOffset.UTC).parse("02/03/2025 10:00"));
    }

    @Test
    void fastPathMatchesGenericParserAcrossDays() {
        for (ZoneId z : List.of(ZoneOffset.UTC, ZoneId.of("America/Bogota"))) {
            TimestampParser p = new TimestampParser("ISO", z);
            for (String s : List.of("2025-01-31 23:59:30", "2025-02-01 00:00:00", "2025-02-01 00:00:30",
                    "2025-12-31 23:59:30", "2024-02-29 12:00:00", "2025-01-31 23:59:30")) {
                assertEquals(java.time.LocalDateTime.parse(s.replace(' ', 'T')).atZone(z).toInstant(), p.parse(s), s);
            }
        }
    }

    @Test
    void rejectsUnknownFormat() {
        assertThrows(IllegalArgumentException.class, () -> new TimestampParser("whatever", ZoneOffset.UTC));
    }
}
