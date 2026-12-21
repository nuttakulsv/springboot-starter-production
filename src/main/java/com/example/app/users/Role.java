package com.example.app.users;

import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Locale;

/** Stored, signed into tokens and returned in JSON as lowercase: "user", "admin". */
public enum Role {
    USER,
    ADMIN;

    @JsonValue
    public String value() {
        return name().toLowerCase(Locale.ROOT);
    }

    @Converter
    static class Column implements AttributeConverter<Role, String> {

        @Override
        public String convertToDatabaseColumn(Role role) {
            return role.value();
        }

        @Override
        public Role convertToEntityAttribute(String value) {
            return Role.valueOf(value.toUpperCase(Locale.ROOT));
        }
    }
}
