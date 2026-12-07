package com.aeroradar.AeroRadar.model;

public enum AircraftStatus {
    LOADING,
    ACTIVE,
    // Reserved for client diagnostics.
    STALE,
    ERROR
}
