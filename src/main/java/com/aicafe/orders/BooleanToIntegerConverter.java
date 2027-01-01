package com.aicafe.orders;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/** Stores Java booleans as SQLite-compatible integer values (0/1). */
@Converter
public class BooleanToIntegerConverter implements AttributeConverter<Boolean, Integer> {
    @Override
    public Integer convertToDatabaseColumn(Boolean value) {
        if (value == null) return null;
        return value ? 1 : 0;
    }

    @Override
    public Boolean convertToEntityAttribute(Integer value) {
        if (value == null) return null;
        if (value == 0) return Boolean.FALSE;
        if (value == 1) return Boolean.TRUE;
        throw new IllegalArgumentException("Expected 0 or 1 for a Boolean database value, got: " + value);
    }
}
