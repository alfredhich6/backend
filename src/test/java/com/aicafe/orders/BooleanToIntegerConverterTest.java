package com.aicafe.orders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class BooleanToIntegerConverterTest {
    private final BooleanToIntegerConverter converter = new BooleanToIntegerConverter();

    @Test
    void convertsBooleanValuesToIntegerAndBack() {
        assertEquals(1, converter.convertToDatabaseColumn(Boolean.TRUE));
        assertEquals(0, converter.convertToDatabaseColumn(Boolean.FALSE));
        assertEquals(Boolean.TRUE, converter.convertToEntityAttribute(1));
        assertEquals(Boolean.FALSE, converter.convertToEntityAttribute(0));
    }

    @Test
    void preservesNullAndRejectsUnexpectedIntegerValues() {
        assertNull(converter.convertToDatabaseColumn(null));
        assertNull(converter.convertToEntityAttribute(null));
        assertThrows(IllegalArgumentException.class, () -> converter.convertToEntityAttribute(2));
    }
}
