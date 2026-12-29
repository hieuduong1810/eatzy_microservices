package com.eatzy.auth.domain.res.driverProfile;

import com.eatzy.auth.domain.DriverProfileRead;
import com.eatzy.auth.domain.User;
import com.eatzy.auth.domain.Role;
import com.eatzy.common.constant.GenderEnum;
import com.eatzy.common.constant.StatusEnum;
import java.math.BigDecimal;
import java.time.LocalDate;

/** Scalar constructor projection; no credentials or inverse User associations are loaded. */
public record DriverPageRow(
        long id,
        String vehicleDetails,
        String status,
        BigDecimal currentLatitude,
        BigDecimal currentLongitude,
        BigDecimal averageRating,
        BigDecimal codLimit,
        Integer completedTrips,
        Boolean autoAccept,
        String nationalIdFront,
        String nationalIdBack,
        String nationalIdNumber,
        StatusEnum nationalIdStatus,
        String nationalIdRejectionReason,
        String profilePhoto,
        StatusEnum profilePhotoStatus,
        String profilePhotoRejectionReason,
        String driverLicenseImage,
        String driverLicenseNumber,
        String driverLicenseClass,
        LocalDate driverLicenseExpiry,
        StatusEnum driverLicenseStatus,
        String driverLicenseRejectionReason,
        String bankName,
        String bankBranch,
        String bankAccountHolder,
        String bankAccountNumber,
        String taxCode,
        String bankAccountImage,
        StatusEnum bankAccountStatus,
        String bankAccountRejectionReason,
        String vehicleType,
        String vehicleBrand,
        String vehicleModel,
        String vehicleLicensePlate,
        Integer vehicleYear,
        String vehicleRegistrationImage,
        StatusEnum vehicleRegistrationStatus,
        String vehicleRegistrationRejectionReason,
        String vehicleInsuranceImage,
        LocalDate vehicleInsuranceExpiry,
        StatusEnum vehicleInsuranceStatus,
        String vehicleInsuranceRejectionReason,
        String vehiclePhoto,
        StatusEnum vehiclePhotoStatus,
        String vehiclePhotoRejectionReason,
        String criminalRecordImage,
        String criminalRecordNumber,
        LocalDate criminalRecordIssueDate,
        StatusEnum criminalRecordStatus,
        String criminalRecordRejectionReason,
        Long userId,
        String userName,
        String userEmail,
        String userPhoneNumber,
        Boolean userIsActive,
        GenderEnum userGender,
        Integer userAge,
        String userAddress,
        String userRoleName,
        Boolean userRoleActive) implements DriverProfileRead {
    @Override public long getId() { return id; }
    @Override public String getVehicleDetails() { return vehicleDetails; }
    @Override public String getStatus() { return status; }
    @Override public Boolean getAutoAccept() { return autoAccept; }
    @Override public BigDecimal getCurrentLatitude() { return currentLatitude; }
    @Override public BigDecimal getCurrentLongitude() { return currentLongitude; }
    @Override public BigDecimal getAverageRating() { return averageRating; }
    @Override public BigDecimal getCodLimit() { return codLimit; }
    @Override public Integer getCompletedTrips() { return completedTrips; }
    @Override public String getNationalIdFront() { return nationalIdFront; }
    @Override public String getNationalIdBack() { return nationalIdBack; }
    @Override public String getNationalIdNumber() { return nationalIdNumber; }
    @Override public StatusEnum getNationalIdStatus() { return nationalIdStatus; }
    @Override public String getNationalIdRejectionReason() { return nationalIdRejectionReason; }
    @Override public String getProfilePhoto() { return profilePhoto; }
    @Override public StatusEnum getProfilePhotoStatus() { return profilePhotoStatus; }
    @Override public String getProfilePhotoRejectionReason() { return profilePhotoRejectionReason; }
    @Override public String getDriverLicenseImage() { return driverLicenseImage; }
    @Override public String getDriverLicenseNumber() { return driverLicenseNumber; }
    @Override public String getDriverLicenseClass() { return driverLicenseClass; }
    @Override public LocalDate getDriverLicenseExpiry() { return driverLicenseExpiry; }
    @Override public StatusEnum getDriverLicenseStatus() { return driverLicenseStatus; }
    @Override public String getDriverLicenseRejectionReason() { return driverLicenseRejectionReason; }
    @Override public String getBankName() { return bankName; }
    @Override public String getBankBranch() { return bankBranch; }
    @Override public String getBankAccountHolder() { return bankAccountHolder; }
    @Override public String getBankAccountNumber() { return bankAccountNumber; }
    @Override public String getTaxCode() { return taxCode; }
    @Override public String getBankAccountImage() { return bankAccountImage; }
    @Override public StatusEnum getBankAccountStatus() { return bankAccountStatus; }
    @Override public String getBankAccountRejectionReason() { return bankAccountRejectionReason; }
    @Override public String getVehicleType() { return vehicleType; }
    @Override public String getVehicleBrand() { return vehicleBrand; }
    @Override public String getVehicleModel() { return vehicleModel; }
    @Override public String getVehicleLicensePlate() { return vehicleLicensePlate; }
    @Override public Integer getVehicleYear() { return vehicleYear; }
    @Override public String getVehicleRegistrationImage() { return vehicleRegistrationImage; }
    @Override public StatusEnum getVehicleRegistrationStatus() { return vehicleRegistrationStatus; }
    @Override public String getVehicleRegistrationRejectionReason() { return vehicleRegistrationRejectionReason; }
    @Override public String getVehicleInsuranceImage() { return vehicleInsuranceImage; }
    @Override public LocalDate getVehicleInsuranceExpiry() { return vehicleInsuranceExpiry; }
    @Override public StatusEnum getVehicleInsuranceStatus() { return vehicleInsuranceStatus; }
    @Override public String getVehicleInsuranceRejectionReason() { return vehicleInsuranceRejectionReason; }
    @Override public String getVehiclePhoto() { return vehiclePhoto; }
    @Override public StatusEnum getVehiclePhotoStatus() { return vehiclePhotoStatus; }
    @Override public String getVehiclePhotoRejectionReason() { return vehiclePhotoRejectionReason; }
    @Override public String getCriminalRecordImage() { return criminalRecordImage; }
    @Override public String getCriminalRecordNumber() { return criminalRecordNumber; }
    @Override public LocalDate getCriminalRecordIssueDate() { return criminalRecordIssueDate; }
    @Override public StatusEnum getCriminalRecordStatus() { return criminalRecordStatus; }
    @Override public String getCriminalRecordRejectionReason() { return criminalRecordRejectionReason; }

    // Transient read adapter for the shared mapper/KYC policy; never persisted.
    @Override public User getUser() {
        if (userId == null) return null;
        Role role = null;
        if (userRoleName != null) {
            role = new Role();
            role.setName(userRoleName);
            role.setActive(Boolean.TRUE.equals(userRoleActive));
        }
        return User.builder().id(userId).name(userName).email(userEmail)
                .phoneNumber(userPhoneNumber).isActive(userIsActive)
                .gender(userGender).age(userAge).address(userAddress).role(role).build();
    }
}
