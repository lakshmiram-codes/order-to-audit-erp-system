package com.factory.orderaudit.common;

import com.factory.orderaudit.exception.BusinessException;

import java.time.LocalDate;
import java.util.Map;
import java.util.regex.Pattern;

public final class GstValidation {

    private static final Pattern GSTIN_PATTERN = Pattern.compile("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$");
    private static final Pattern PAN_PATTERN = Pattern.compile("^[A-Z]{5}[0-9]{4}[A-Z]$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[+]?[0-9\\-\\s]{10,15}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    private static final Pattern PINCODE_PATTERN = Pattern.compile("^[0-9]{6}$");
    private static final Pattern STATE_CODE_PATTERN = Pattern.compile("^[0-9]{2}$");

    private static final Map<String, String> INDIAN_STATE_CODES = Map.ofEntries(
            Map.entry("01", "Jammu and Kashmir"),
            Map.entry("02", "Himachal Pradesh"),
            Map.entry("03", "Punjab"),
            Map.entry("04", "Chandigarh"),
            Map.entry("05", "Uttarakhand"),
            Map.entry("06", "Haryana"),
            Map.entry("07", "Delhi"),
            Map.entry("08", "Rajasthan"),
            Map.entry("09", "Uttar Pradesh"),
            Map.entry("10", "Bihar"),
            Map.entry("11", "Sikkim"),
            Map.entry("12", "Arunachal Pradesh"),
            Map.entry("13", "Nagaland"),
            Map.entry("14", "Manipur"),
            Map.entry("15", "Mizoram"),
            Map.entry("16", "Tripura"),
            Map.entry("17", "Meghalaya"),
            Map.entry("18", "Assam"),
            Map.entry("19", "West Bengal"),
            Map.entry("20", "Jharkhand"),
            Map.entry("21", "Odisha"),
            Map.entry("22", "Chhattisgarh"),
            Map.entry("23", "Madhya Pradesh"),
            Map.entry("24", "Gujarat"),
            Map.entry("26", "Dadra and Nagar Haveli and Daman and Diu"),
            Map.entry("27", "Maharashtra"),
            Map.entry("29", "Karnataka"),
            Map.entry("30", "Goa"),
            Map.entry("31", "Lakshadweep"),
            Map.entry("32", "Kerala"),
            Map.entry("33", "Tamil Nadu"),
            Map.entry("34", "Puducherry"),
            Map.entry("35", "Andaman and Nicobar Islands"),
            Map.entry("36", "Telangana"),
            Map.entry("37", "Andhra Pradesh"),
            Map.entry("38", "Ladakh")
    );

    private GstValidation() {
    }

    public static String normalizeStateCode(String stateCode, String state) {
        String code = stateCode == null ? "" : stateCode.trim();
        String st = state == null ? "" : state.trim();
        if (!STATE_CODE_PATTERN.matcher(code).matches() || !INDIAN_STATE_CODES.containsKey(code)) {
            throw new BusinessException("Invalid Indian GST state code: " + code);
        }
        String expectedState = INDIAN_STATE_CODES.get(code);
        if (!st.isBlank() && !expectedState.equalsIgnoreCase(st)) {
            throw new BusinessException("State '" + st + "' is inconsistent with GST state code '" + code + "' (" + expectedState + ")");
        }
        return code;
    }

    public static String validateGstin(String gstin, String stateCode) {
        if (gstin == null || gstin.isBlank()) {
            return null;
        }
        String normalized = gstin.trim().toUpperCase();
        if (!GSTIN_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException("Invalid GSTIN format: " + normalized);
        }
        if (stateCode != null && !normalized.startsWith(stateCode.trim())) {
            throw new BusinessException("GSTIN state prefix does not match state code " + stateCode.trim());
        }
        return normalized;
    }

    public static String validatePan(String pan) {
        if (pan == null || pan.isBlank()) {
            return null;
        }
        String normalized = pan.trim().toUpperCase();
        if (!PAN_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException("Invalid PAN format: " + normalized);
        }
        return normalized;
    }

    public static String validatePhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String trimmed = phone.trim();
        String digitsOnly = trimmed.replaceAll("[^0-9]", "");
        if (!PHONE_PATTERN.matcher(trimmed).matches() || digitsOnly.length() < 10) {
            throw new BusinessException("Invalid mobile/phone number: " + trimmed);
        }
        return trimmed;
    }

    public static String validateEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        String normalized = email.trim().toLowerCase();
        if (!EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new BusinessException("Invalid email address: " + email);
        }
        return normalized;
    }

    public static String validatePincode(String pincode) {
        if (pincode == null || pincode.isBlank()) {
            return null;
        }
        String trimmed = pincode.trim();
        if (!PINCODE_PATTERN.matcher(trimmed).matches()) {
            throw new BusinessException("Invalid 6-digit PIN code: " + trimmed);
        }
        return trimmed;
    }

    public static void validateDateRange(LocalDate effectiveFrom, LocalDate effectiveTo) {
        if (effectiveFrom == null) {
            throw new BusinessException("Effective from date is required");
        }
        if (effectiveTo != null && effectiveTo.isBefore(effectiveFrom)) {
            throw new BusinessException("Effective to date cannot be earlier than effective from date");
        }
    }

    public static boolean rangesOverlap(LocalDate startA, LocalDate endA, LocalDate startB, LocalDate endB) {
        LocalDate effectiveEndA = endA != null ? endA : LocalDate.MAX;
        LocalDate effectiveEndB = endB != null ? endB : LocalDate.MAX;
        return !effectiveEndA.isBefore(startB) && !effectiveEndB.isBefore(startA);
    }
}
