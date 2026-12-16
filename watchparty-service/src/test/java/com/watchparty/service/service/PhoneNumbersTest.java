package com.watchparty.service.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PhoneNumbersTest {
    @Test
    void normalisesFormattingAndIndianCountryCode() {
        assertThat(PhoneNumbers.normalize("9000000002")).contains("9000000002");
        assertThat(PhoneNumbers.normalize("+91 90000-00002")).contains("9000000002");
        assertThat(PhoneNumbers.normalize("(900) 000 0002")).contains("9000000002");
        assertThat(PhoneNumbers.normalize("+1 415 555 0100")).contains("14155550100");
    }

    @Test
    void rejectsGarbage() {
        assertThat(PhoneNumbers.normalize("12")).isEmpty();
        assertThat(PhoneNumbers.normalize("abcdefghij")).isEmpty();
        assertThat(PhoneNumbers.normalize(null)).isEmpty();
    }
}
