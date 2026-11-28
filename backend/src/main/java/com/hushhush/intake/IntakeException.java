package com.hushhush.intake;

/** The workbook cannot be read at all (wrong format, too large, required sheet or column missing). */
public class IntakeException extends Exception {
    private final String code;

    public IntakeException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
