package com.idtc.backend.auth.dto;

public final class PasswordPolicy {

    public static final int MIN_LENGTH = 6;
    public static final int MAX_LENGTH = 32;
    public static final String LETTER_AND_DIGIT = "(?s)(?=.*\\p{L})(?=.*[0-9]).*";

    private PasswordPolicy() {}
}
