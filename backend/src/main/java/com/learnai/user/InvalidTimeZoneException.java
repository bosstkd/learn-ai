package com.learnai.user;

/** 400 : en-tête {@link LearnerTimeZones#HEADER} qui n'est pas un fuseau IANA connu. */
public class InvalidTimeZoneException extends RuntimeException {

    public static final String FIELD_MESSAGE = "Use an IANA time zone such as Europe/London.";

    public InvalidTimeZoneException() {
        super("Invalid time zone.");
    }
}
