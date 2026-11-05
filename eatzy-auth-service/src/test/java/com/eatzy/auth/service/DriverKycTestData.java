package com.eatzy.auth.service;

import com.eatzy.auth.domain.DriverProfile;
import com.eatzy.common.constant.StatusEnum;

import java.time.LocalDate;

/** Entirely synthetic approved documents for tests that exercise real driver allocation. */
public final class DriverKycTestData {
    private DriverKycTestData() {}

    public static DriverProfile approved(DriverProfile p) {
        p.setVehicleDetails("Synthetic approved vehicle");
        p.setNationalIdFront("https://images.example.test/id-front");
        p.setNationalIdBack("https://images.example.test/id-back");
        p.setNationalIdNumber("TEST-ID-123456");
        p.setProfilePhoto("https://images.example.test/photo");
        p.setDriverLicenseImage("https://images.example.test/license");
        p.setDriverLicenseNumber("TEST-LICENSE-123456");
        p.setDriverLicenseClass("A1");
        p.setDriverLicenseExpiry(LocalDate.of(2099, 12, 31));
        p.setBankName("Synthetic bank");
        p.setBankBranch("Synthetic branch");
        p.setBankAccountHolder("Synthetic owner");
        p.setBankAccountNumber("000000123456");
        p.setTaxCode("TEST-TAX-123456");
        p.setVehicleType("MANUAL");
        p.setVehicleBrand("Synthetic");
        p.setVehicleModel("Model");
        p.setVehicleLicensePlate("TEST-123456");
        p.setVehicleYear(2022);
        p.setVehicleRegistrationImage("https://images.example.test/registration");
        p.setVehicleInsuranceImage("https://images.example.test/insurance");
        p.setVehicleInsuranceExpiry(LocalDate.of(2099, 12, 31));
        p.setVehiclePhoto("https://images.example.test/vehicle");
        p.setCriminalRecordImage("https://images.example.test/record");
        p.setCriminalRecordNumber("TEST-RECORD-123456");
        p.setCriminalRecordIssueDate(LocalDate.of(2020, 1, 1));
        p.setNationalIdStatus(StatusEnum.APPROVED);
        p.setProfilePhotoStatus(StatusEnum.APPROVED);
        p.setDriverLicenseStatus(StatusEnum.APPROVED);
        p.setBankAccountStatus(StatusEnum.APPROVED);
        p.setVehicleRegistrationStatus(StatusEnum.APPROVED);
        p.setVehicleInsuranceStatus(StatusEnum.APPROVED);
        p.setVehiclePhotoStatus(StatusEnum.APPROVED);
        p.setCriminalRecordStatus(StatusEnum.APPROVED);
        return p;
    }
}
