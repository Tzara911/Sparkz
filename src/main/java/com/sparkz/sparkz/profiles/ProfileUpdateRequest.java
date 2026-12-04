// Sparkz Group
// This file lists the fields a user is allowed to edit about their own profile.

package com.sparkz.sparkz.profiles;

import java.time.LocalDate;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;


public class ProfileUpdateRequest {

    @NotBlank
    private String username;

    @NotBlank
    @Email
    private String email;

    private String firstName;
    private String lastName;
    private String schoolName;
    private String gradeYear;
    private String address;
    private String phone;
    private LocalDate dob;
    private String timeZone;
    private String bio;
    private String avatarUrl;
    /** "student", "teacher" or "both" (learn / teach / both). Null keeps the current choice. */
    private String userType;
    @DecimalMin("1.0")
    @DecimalMax("5.0")
    private Double minStudentRating;

    private boolean ratingProvided;

    boolean ratingProvided() { return ratingProvided; }
    public Double getMinStudentRating() { return minStudentRating; }
    public void setMinStudentRating(Double minStudentRating) {
        this.minStudentRating = minStudentRating;
        this.ratingProvided = true;
    }

    public String getUserType() {
        return userType;
    }

    public void setUserType(String userType) {
        this.userType = userType;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getSchoolName() {
        return schoolName;
    }

    public void setSchoolName(String schoolName) {
        this.schoolName = schoolName;
    }

    public String getGradeYear() {
        return gradeYear;
    }

    public void setGradeYear(String gradeYear) {
        this.gradeYear = gradeYear;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public LocalDate getDob() {
        return dob;
    }

    public void setDob(LocalDate dob) {
        this.dob = dob;
    }

    public String getTimeZone() {
        return timeZone;
    }

    public void setTimeZone(String timeZone) {
        this.timeZone = timeZone;
    }

    public String getBio() {
        return bio;
    }

    public void setBio(String bio) {
        this.bio = bio;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public void setAvatarUrl(String avatarUrl) {
        this.avatarUrl = avatarUrl;
    }
}
