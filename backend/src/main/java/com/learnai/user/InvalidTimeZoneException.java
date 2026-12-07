package com.learnai.user;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** 400 : en-tête {@link LearnerTimeZones#HEADER} qui n'est pas un fuseau IANA connu. */
public class InvalidTimeZoneException extends CodedException {

    public static final String FIELD_MESSAGE = ErrorCode.TIME_ZONE_FORMAT.message();

    public InvalidTimeZoneException() {
        super(ErrorCode.TIME_ZONE_INVALID);
    }
}
