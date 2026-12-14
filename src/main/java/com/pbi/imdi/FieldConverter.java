package com.pbi.imdi;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Types;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;

final class FieldConverter {
    private FieldConverter() { }
    static int jdbcType(ImdiProperties.FieldMapping mapping) {
        return switch (mapping.getType().toUpperCase(Locale.ROOT)) {
            case "STRING" -> Types.VARCHAR;
            case "DECIMAL" -> Types.DECIMAL;
            case "INTEGER" -> Types.INTEGER;
            case "LONG" -> Types.BIGINT;
            case "DATE" -> Types.DATE;
            default -> throw new IllegalArgumentException("Unsupported mapping type: " + mapping.getType());
        };
    }
    static Object convert(String raw, ImdiProperties.FieldMapping mapping) {
        if (raw == null || mapping.getNullValues().contains(raw.trim())) return null;
        return switch (jdbcType(mapping)) {
            case Types.VARCHAR -> raw;
            case Types.DECIMAL -> new BigDecimal(raw.trim());
            case Types.INTEGER -> Integer.valueOf(raw.trim());
            case Types.BIGINT -> Long.valueOf(raw.trim());
            case Types.DATE -> Date.valueOf(LocalDate.parse(raw.trim(), DateTimeFormatter
                    .ofPattern(mapping.getDateFormat().replace("yyyy", "uuuu"))
                    .withResolverStyle(ResolverStyle.STRICT)));
            default -> throw new IllegalArgumentException("Unsupported mapping type");
        };
    }
}
