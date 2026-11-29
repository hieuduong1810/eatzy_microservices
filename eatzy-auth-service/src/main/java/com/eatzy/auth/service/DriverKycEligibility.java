package com.eatzy.auth.service;

import com.eatzy.auth.domain.DriverProfileRead;
import com.eatzy.auth.util.SecurityUtil;
import com.eatzy.common.constant.StatusEnum;

import java.time.*;
import java.util.stream.Stream;

public final class DriverKycEligibility {
    private DriverKycEligibility() {}

    public static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
    }

    public static boolean allApproved(DriverProfileRead p) {
        return Stream.of(
                        p.getNationalIdStatus(),
                        p.getProfilePhotoStatus(),
                        p.getDriverLicenseStatus(),
                        p.getBankAccountStatus(),
                        p.getVehicleRegistrationStatus(),
                        p.getVehicleInsuranceStatus(),
                        p.getVehiclePhotoStatus(),
                        p.getCriminalRecordStatus())
                .allMatch(s -> s == StatusEnum.APPROVED);
    }

    public static boolean completeDocuments(DriverProfileRead p, LocalDate today) {
        if (!Stream.of(
                        p.getNationalIdFront(),
                        p.getNationalIdBack(),
                        p.getNationalIdNumber(),
                        p.getProfilePhoto(),
                        p.getDriverLicenseImage(),
                        p.getDriverLicenseNumber(),
                        p.getDriverLicenseClass(),
                        p.getBankName(),
                        p.getBankAccountHolder(),
                        p.getBankAccountNumber(),
                        p.getTaxCode(),
                        p.getVehicleType(),
                        p.getVehicleBrand(),
                        p.getVehicleModel(),
                        p.getVehicleLicensePlate(),
                        p.getVehicleRegistrationImage(),
                        p.getVehicleInsuranceImage(),
                        p.getVehiclePhoto(),
                        p.getCriminalRecordImage(),
                        p.getCriminalRecordNumber())
                .allMatch(s -> s != null && !s.isBlank())) return false;
        return p.getNationalIdNumber().length() >= 6
                && p.getDriverLicenseNumber().length() >= 6
                && p.getCriminalRecordNumber().length() >= 6
                && p.getTaxCode().length() >= 8
                && p.getVehicleLicensePlate().length() >= 6
                && p.getBankAccountNumber().matches("[0-9]{6,20}")
                && p.getVehicleYear() != null
                && p.getVehicleYear() >= 1000
                && p.getVehicleYear() <= 9999
                && p.getCriminalRecordIssueDate() != null
                && !p.getCriminalRecordIssueDate().isAfter(today)
                && (p.getDriverLicenseExpiry() == null
                        || !p.getDriverLicenseExpiry().isBefore(today))
                && (p.getVehicleInsuranceExpiry() == null
                        || !p.getVehicleInsuranceExpiry().isBefore(today));
    }

    public static boolean eligible(DriverProfileRead p) {
        var user = p.getUser();
        return user != null
                && Boolean.TRUE.equals(user.getIsActive())
                && SecurityUtil.authorities(user.getRole()).contains("ROLE_DRIVER")
                && allApproved(p)
                && completeDocuments(p, today());
    }
}
