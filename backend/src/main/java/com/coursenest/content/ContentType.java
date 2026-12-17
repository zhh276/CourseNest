package com.coursenest.content;

import java.util.Locale;

public enum ContentType {
    FILE,
    NOTE,
    QUESTION;

    public static ContentType tryParse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    public boolean isAuthorEditable() {
        return this == NOTE || this == QUESTION;
    }
}
