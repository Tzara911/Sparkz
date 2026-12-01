//Task 39: describes why a school email could not be used to verify a school 

package com.sparkz.sparkz.profiles;


public class SchoolVerificationException extends RuntimeException {

    public enum Reason {
        //sign-in provider has not confirmed the user owns this email address 
        EMAIL_NOT_VERIFIED,
        //text is not a usable email address 
        INVALID_EMAIL,
        //email is valid, but the domain is not a supported school
        UNSUPPORTED_DOMAIN
    }

    private final Reason reason;

    public SchoolVerificationException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}