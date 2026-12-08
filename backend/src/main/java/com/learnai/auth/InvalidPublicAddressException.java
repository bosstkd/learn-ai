package com.learnai.auth;

import com.learnai.error.CodedException;
import com.learnai.error.ErrorCode;

/** Adresse publique refusée (400, {@code errors.url}). */
public class InvalidPublicAddressException extends CodedException {

    public InvalidPublicAddressException() {
        super(ErrorCode.AUTH_PUBLIC_ADDRESS_INVALID);
    }
}
