package co.edu.icesi.smartgrid.analytics.io;

import java.util.ArrayList;
import java.util.List;

/** Separador CSV mínimo: rápido cuando la línea no tiene comillas; soporta comillas dobles RFC 4180 básicas. */
public final class CsvRow {

    private CsvRow() {
    }

    public static List<String> split(String line, char delimiter) {
        List<String> out = new ArrayList<>();
        if (line.indexOf('"') < 0) {
            int start = 0;
            for (int i = 0; i < line.length(); i++) {
                if (line.charAt(i) == delimiter) {
                    out.add(line.substring(start, i).trim());
                    start = i + 1;
                }
            }
            out.add(line.substring(start).trim());
            return out;
        }
        StringBuilder sb = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        sb.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    sb.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == delimiter) {
                out.add(sb.toString().trim());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        out.add(sb.toString().trim());
        return out;
    }

    /** Elimina BOM UTF-8 si está al inicio (frecuente en CSV exportados). */
    public static String stripBom(String s) {
        return !s.isEmpty() && s.charAt(0) == '﻿' ? s.substring(1) : s;
    }
}
