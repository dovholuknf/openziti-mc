package org.openziti.minecraft.identity;

/** Enrollment failed. The cause is whatever the SDK threw; its message can quote the token, so it is never shown. */
public final class EnrollException extends Exception {

    public EnrollException(String message, Throwable cause) {
        super(message, cause);
    }
}
