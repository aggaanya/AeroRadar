package com.aeroradar.AeroRadar.automation.websocket;

public record InterceptionStatistics(long intercepted, long forwarded, long snapshots, long aircraftUpdates,
                                     long parsingFailures, long duplicateOrOutdated, long missingSequences,
                                     long streamMismatches, long forwardingFailures, long closedBeforeForwarding,
                                     long connectionsOpened, long connectionsClosed,
                                     Long minimumForwardingNanos, Long maximumForwardingNanos) {}
