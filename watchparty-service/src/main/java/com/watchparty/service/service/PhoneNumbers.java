package com.watchparty.service.service;

import java.util.Optional;

/**
 * Normalises phone numbers so login and allowList compare equal: strips spaces, dashes, brackets and
 * a leading '+'; an Indian number with country code (91XXXXXXXXXX) is reduced to its 10 digits.
 */
public final class PhoneNumbers {
    private PhoneNumbers() {
    }

    public static Optional<String> normalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String s = raw.replaceAll("[\\s\\-()]", "");
        if (s.startsWith("+")) {
            s = s.substring(1);
        }
        if (!s.matches("\\d{10,13}")) {
            return Optional.empty();
        }
        if (s.length() == 12 && s.startsWith("91")) {
            s = s.substring(2);
        }
        return Optional.of(s);
    }
}
