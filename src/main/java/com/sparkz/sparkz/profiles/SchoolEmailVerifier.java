//Task 39: decides which school a verified email address belongs to 


package com.sparkz.sparkz.profiles;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.sparkz.sparkz.profiles.SchoolVerificationException.Reason;


/*
    decision logic: given the email address and whether the sign in 
    system has already confirmed the user owns it, return the school's 
    name or throw SchoolVerificationException
*/


@Component
public class SchoolEmailVerifier {

    //lower-case domain -> school name
    private final Map<String, String> domainToSchool = new LinkedHashMap<>();

    @Autowired
    public SchoolEmailVerifier(SchoolDomainProperties properties) {
        this(properties.getEmailDomains());
    }

    public SchoolEmailVerifier(Map<String, String> emailDomains) {
        emailDomains.forEach((domain, school) -> {
            if (domain != null && !domain.isBlank() && school != null && !school.isBlank()) {
                domainToSchool.put(domain.trim().toLowerCase(Locale.ROOT), school.trim());
            }
        });
    }


    /*
        @param email: the email address the user signed in with
        
        @param emailVerified true only if the sign-in provider confirmed the user owns it
        
        @return the name of the school for this email's domain
     */

    public String schoolFor(String email, boolean emailVerified) {
        //first, make sure to never reveal which domains are supported to an unverified address.
        if (!emailVerified) {
            throw new SchoolVerificationException(Reason.EMAIL_NOT_VERIFIED,
                "Your school email has not been verified.");
        }
        String domain = domainOf(email);

        /*
            a domain matches if it's exactly the school's domain or a real subdomain of it (cs.ilstu.edu).

            The "." in the comparison stops lookalikes like notilstu.edu.
        
            if several entries match, the most specific (longest) one wins. 
            
            **example: if "ilstu.edu" and "cs.ilstu.edu" are supported, "cs.ilstu.edu" is the winner for "cs.ilstu.edu" and "ilstu.edu" is the winner for "math.ilstu.edu".
        */
        String bestDomain = null;
        for (String supported : domainToSchool.keySet()) {
            boolean matches = domain.equals(supported) || domain.endsWith("." + supported);
            if (matches && (bestDomain == null || supported.length() > bestDomain.length())) {
                bestDomain = supported;
            }
        }
        if (bestDomain == null) {
            throw new SchoolVerificationException(Reason.UNSUPPORTED_DOMAIN,
                "That email domain is not a supported school.");
        }
        return domainToSchool.get(bestDomain);
    }

    //returns the lowercase domain part or throws INVALID_EMAIL
    private static String domainOf(String email) {
        if (email == null) {
            throw invalid();
        }
        String value = email.trim().toLowerCase(Locale.ROOT);
        int at = value.indexOf('@');
        boolean exactlyOneAt = at > 0 && at == value.lastIndexOf('@');
        if (!exactlyOneAt || at == value.length() - 1) {
            throw invalid();
        }
        String domain = value.substring(at + 1);
        boolean hasWhitespace = value.chars().anyMatch(Character::isWhitespace);
        boolean badDots = domain.startsWith(".") || domain.endsWith(".") || domain.contains("..");
        if (hasWhitespace || badDots || !domain.contains(".")) {
            throw invalid();
        }
        return domain;
    }

    private static SchoolVerificationException invalid() {
        return new SchoolVerificationException(Reason.INVALID_EMAIL, "That is not a valid email address.");
    }
}