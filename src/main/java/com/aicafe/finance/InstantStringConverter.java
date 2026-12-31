package com.aicafe.finance;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.time.Instant;

@Converter
public class InstantStringConverter implements AttributeConverter<Instant, String> {
    @Override public String convertToDatabaseColumn(Instant value) { return value == null ? null : value.toString(); }
    @Override public Instant convertToEntityAttribute(String value) { return value == null ? null : Instant.parse(value); }
}
