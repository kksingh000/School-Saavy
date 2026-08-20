package com.schoolsaavy.fees.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code payments.method} — {@code ENUM('Cash','UPI','Card','BankTransfer')}.
 *
 * <p>Note this is the LIVE payments table's set. The legacy {@code fee_payments}
 * table has a different one — {@code ('Cash','Bank Transfer','Cheque','Card',
 * 'Online','UPI')} — with a space in "Bank Transfer" where this one has none.
 * The two are not interchangeable (A3).
 */
public enum PaymentMethod {

    CASH("Cash"),
    UPI("UPI"),
    CARD("Card"),
    BANK_TRANSFER("BankTransfer");

    private final String value;

    PaymentMethod(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static PaymentMethod fromValue(String value) {
        return parse(value).orElseThrow(() ->
                new IllegalArgumentException("Unknown payment method: " + value));
    }

    public static Optional<PaymentMethod> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(m -> m.value.equalsIgnoreCase(value))
                .findFirst();
    }

    @Converter
    public static class PaymentMethodConverter implements AttributeConverter<PaymentMethod, String> {
        @Override
        public String convertToDatabaseColumn(PaymentMethod attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public PaymentMethod convertToEntityAttribute(String dbData) {
            return parse(dbData).orElse(null);
        }
    }
}
