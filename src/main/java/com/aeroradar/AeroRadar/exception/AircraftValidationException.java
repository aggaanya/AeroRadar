package com.aeroradar.AeroRadar.exception;

public final class AircraftValidationException extends IllegalArgumentException {
    private final String code;
    private final String field;
    private final Object rejectedValue;

    public AircraftValidationException(String code, String field, Object rejectedValue, String message) {
        super(message);
        this.code = code;
        this.field = field;
        this.rejectedValue = rejectedValue;
    }

    public String code() {
        return code;
    }

    public String field() {
        return field;
    }

    public Object rejectedValue() {
        return rejectedValue;
    }
}
