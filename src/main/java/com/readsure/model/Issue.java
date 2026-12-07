package com.readsure.model;

/** One failed validation rule. {@code field} names the invoice field it concerns. */
public record Issue(String field, String rule, String message) {
}
