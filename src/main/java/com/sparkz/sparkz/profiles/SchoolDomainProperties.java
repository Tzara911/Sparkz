//Task 39: list of school email domains Sparkz supports

package com.sparkz.sparkz.profiles;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;


/*
    Maps a school email domain to the school's name

    sparkz.schools.email-domains[ilstu.edu]=Illinois State University

    the school name has to match the name listed in sparkz.matching.supported-schools,
    since the same-school matching compares profiles.school_name against that list
*/

@Component
@ConfigurationProperties(prefix = "sparkz.schools")
public class SchoolDomainProperties {

    private Map<String, String> emailDomains = new LinkedHashMap<>();

    public Map<String, String> getEmailDomains() {
        return emailDomains;
    }

    public void setEmailDomains(Map<String, String> emailDomains) {
        this.emailDomains = emailDomains;
    }
}