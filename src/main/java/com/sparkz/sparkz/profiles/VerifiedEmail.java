//Task 39

//an email address from the sign-in token + whether the sign-in provider confirmed it 

package com.sparkz.sparkz.profiles;

public record VerifiedEmail(String address, boolean verified) {}