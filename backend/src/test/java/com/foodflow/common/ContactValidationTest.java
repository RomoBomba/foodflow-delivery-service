package com.foodflow.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class ContactValidationTest {


    @ParameterizedTest
    @CsvSource(delimiterString = "|", value = {
            "+7 (999) 123-45-67",
            "79990000000",
            "+1 (555) 555-0100",
            "1234567890",
            "+123456789012345",
            "(812) 123-45-67"
    })
    void acceptsValidPhoneNumbers(String phone) {
        assertThat(ContactValidation.phoneError(phone)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "123456789",
            "1234567890123456",
            "1111111111",
            "222222222222222",
            "+7 (999) 123-45-6x",
            "abcdefghij",
            "12345678901234567890123456"
    })
    void rejectsInvalidPhoneNumbers(String phone) {
        assertThat(ContactValidation.phoneError(phone)).isNotBlank();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void rejectsEmptyPhone(String phone) {
        assertThat(ContactValidation.phoneError(phone)).isNotBlank();
    }

    @Test
    void acceptsPhoneAtExactly25Characters() {
        String phone = "1-2-3-4-5-6-7-8-9-0" + "-".repeat(6);
        assertThat(phone).hasSize(25);
        assertThat(ContactValidation.phoneError(phone)).isNull();
    }

    @Test
    void rejectsPhoneLongerThan25CharactersEvenWithValidDigits() {
        String phone = "1-2-3-4-5-6-7-8-9-0" + "-".repeat(7);
        assertThat(phone).hasSize(26);
        assertThat(ContactValidation.phoneError(phone)).isNotBlank();
    }


    @ParameterizedTest
    @CsvSource(delimiterString = "|", value = {
            "+7 (999) 123-45-67",
            "user@example.com",
            "a@b.co",
            "+7 (999) 123-45-67; user@example.com",
            "user@example.com,user2@example.com"
    })
    void acceptsValidContacts(String contacts) {
        assertThat(ContactValidation.contactsError(contacts)).isNull();
    }

    @Test
    void acceptsNewlineSeparatedContacts() {
        assertThat(ContactValidation.contactsError("+7 (999) 123-45-67\nuser@example.com")).isNull();
    }

    @Test
    void acceptsEmailAtExactly254Characters() {
        String email = "a".repeat(249) + "@b.co";
        assertThat(email).hasSize(254);
        assertThat(ContactValidation.contactsError(email)).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "|", value = {
            "hello world",
            "notanemail",
            "a@b",
            "user@example.com; badcontact"
    })
    void rejectsInvalidContacts(String contacts) {
        assertThat(ContactValidation.contactsError(contacts)).isNotBlank();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   "})
    void rejectsBlankContacts(String contacts) {
        assertThat(ContactValidation.contactsError(contacts)).isNotBlank();
    }

    @Test
    void rejectsEmailLongerThan254Characters() {
        String email = "a".repeat(250) + "@b.co";
        assertThat(email).hasSize(255);
        assertThat(ContactValidation.contactsError(email)).isNotBlank();
    }

    @Test
    void rejectsContactsLongerThan500Characters() {
        assertThat(ContactValidation.contactsError("a".repeat(501))).isNotBlank();
    }
}
