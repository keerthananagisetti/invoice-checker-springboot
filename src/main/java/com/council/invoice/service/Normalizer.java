package com.council.invoice.service;

/** Makes the same supplier / invoice number compare equal however it is written. */
public final class Normalizer {
    private Normalizer() {
    }

    /** "ACME Ltd." and "Acme Limited" are the same supplier. */
    public static String vendor(String v) {
        if (v == null) return "";
        String s = v.toLowerCase().replaceAll("[^a-z0-9 ]", " ");
        s = s.replaceAll("\\b(ltd|limited|plc|llp|inc|co|company|the|uk)\\b", " ");
        return s.replaceAll("\\s+", " ").trim();
    }

    /** "INV-00123", "inv 123" and "123" are treated as the same invoice number. */
    public static String invoiceNumber(String n) {
        if (n == null) return "";
        String s = n.toUpperCase().replaceAll("[^A-Z0-9]", "");
        s = s.replaceFirst("^(INVOICE|INV|NO)", "");
        s = s.replaceFirst("^0+(?=.)", "");
        return s;
    }

    public static String digits(String s) {
        return s == null ? "" : s.replaceAll("[^0-9]", "");
    }
}
