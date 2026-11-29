package com.company.nopar.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InspectionPhotoTypeTest {

    @Test
    void givenKnownSlug_whenFromSlug_thenFindsTheType() {
        assertThat(InspectionPhotoType.fromSlug("odometer")).contains(InspectionPhotoType.ODOMETER);
        assertThat(InspectionPhotoType.fromSlug("beacon")).contains(InspectionPhotoType.BEACON);
        assertThat(InspectionPhotoType.fromSlug("exterior")).contains(InspectionPhotoType.EXTERIOR);
        assertThat(InspectionPhotoType.fromSlug("front")).contains(InspectionPhotoType.FRONT);
        assertThat(InspectionPhotoType.fromSlug("left")).contains(InspectionPhotoType.LEFT);
        assertThat(InspectionPhotoType.fromSlug("right")).contains(InspectionPhotoType.RIGHT);
        assertThat(InspectionPhotoType.fromSlug("rear")).contains(InspectionPhotoType.REAR);
        assertThat(InspectionPhotoType.fromSlug("return-odometer")).contains(InspectionPhotoType.RETURN_ODOMETER);
    }

    @Test
    void givenUnknownSlug_whenFromSlug_thenEmpty() {
        assertThat(InspectionPhotoType.fromSlug("passport")).isEmpty();
        assertThat(InspectionPhotoType.fromSlug("ODOMETER")).isEmpty();
        assertThat(InspectionPhotoType.fromSlug("")).isEmpty();
        assertThat(InspectionPhotoType.fromSlug(null)).isEmpty();
    }

    @Test
    void givenInspection_whenStoredNameOf_thenEachTypeReadsItsOwnField() {
        VehicleInspection inspection = new VehicleInspection();
        inspection.setOdometerPhotoPath("odo.jpg");
        inspection.setBeaconPhotoPath("beacon.png");
        inspection.setExteriorPhotosPath("ext.jpg");
        inspection.setExteriorFrontPhotoPath("front.jpg");
        inspection.setExteriorLeftPhotoPath("left.jpg");
        inspection.setExteriorRightPhotoPath("right.png");
        inspection.setExteriorRearPhotoPath("rear.jpg");
        inspection.setReturnOdometerPhotoPath("vuelta.jpg");

        assertThat(InspectionPhotoType.ODOMETER.storedNameOf(inspection)).isEqualTo("odo.jpg");
        assertThat(InspectionPhotoType.BEACON.storedNameOf(inspection)).isEqualTo("beacon.png");
        assertThat(InspectionPhotoType.EXTERIOR.storedNameOf(inspection)).isEqualTo("ext.jpg");
        assertThat(InspectionPhotoType.FRONT.storedNameOf(inspection)).isEqualTo("front.jpg");
        assertThat(InspectionPhotoType.LEFT.storedNameOf(inspection)).isEqualTo("left.jpg");
        assertThat(InspectionPhotoType.RIGHT.storedNameOf(inspection)).isEqualTo("right.png");
        assertThat(InspectionPhotoType.REAR.storedNameOf(inspection)).isEqualTo("rear.jpg");
        assertThat(InspectionPhotoType.RETURN_ODOMETER.storedNameOf(inspection)).isEqualTo("vuelta.jpg");
    }

    @Test
    void givenMissingOrBlankPhoto_whenStoredNameOf_thenNull() {
        VehicleInspection inspection = new VehicleInspection();
        inspection.setBeaconPhotoPath("   ");

        assertThat(InspectionPhotoType.ODOMETER.storedNameOf(inspection)).isNull();
        assertThat(InspectionPhotoType.BEACON.storedNameOf(inspection)).isNull();
    }

    @Test
    void givenInspectionId_whenUrlFor_thenRelativeApiPath() {
        assertThat(InspectionPhotoType.ODOMETER.urlFor(42L)).isEqualTo("/api/v1/inspections/42/photos/odometer");
        assertThat(InspectionPhotoType.EXTERIOR.urlFor(42L)).isEqualTo("/api/v1/inspections/42/photos/exterior");
        assertThat(InspectionPhotoType.RETURN_ODOMETER.urlFor(42L)).isEqualTo("/api/v1/inspections/42/photos/return-odometer");
        assertThat(InspectionPhotoType.FRONT.urlFor(42L)).isEqualTo("/api/v1/inspections/42/photos/front");
        assertThat(InspectionPhotoType.REAR.urlFor(42L)).isEqualTo("/api/v1/inspections/42/photos/rear");
    }
}
