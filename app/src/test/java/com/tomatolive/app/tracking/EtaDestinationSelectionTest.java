package com.tomatolive.app.tracking;

import com.tomatolive.app.tracking.OrderTrackingService.DestinationTarget;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit tests verifying ETA destination switches from restaurant to customer delivery
 * coordinates after pickup, with safe fallback when delivery coordinates are omitted.
 */
class EtaDestinationSelectionTest {

    @Test
    void targetsRestaurantBeforePickup() {
        DestinationTarget target = OrderTrackingService.selectEtaDestination(
                "ASSIGNED", 12.9716, 77.5946, 12.9352, 77.6245);

        assertThat(target.targetType()).isEqualTo("RESTAURANT");
        assertThat(target.latitude()).isEqualTo(12.9716);
        assertThat(target.longitude()).isEqualTo(77.5946);
    }

    @Test
    void targetsDeliveryCoordinatesAfterPickupWhenPresent() {
        DestinationTarget target = OrderTrackingService.selectEtaDestination(
                "PICKED_UP", 12.9716, 77.5946, 12.9352, 77.6245);

        assertThat(target.targetType()).isEqualTo("DELIVERY_ADDRESS");
        assertThat(target.latitude()).isEqualTo(12.9352);
        assertThat(target.longitude()).isEqualTo(77.6245);
    }

    @Test
    void fallsBackToRestaurantWhenPickedUpOrderHasNoDeliveryCoordinates() {
        DestinationTarget target = OrderTrackingService.selectEtaDestination(
                "PICKED_UP", 12.9716, 77.5946, null, null);

        assertThat(target.targetType()).isEqualTo("RESTAURANT_FALLBACK");
        assertThat(target.latitude()).isEqualTo(12.9716);
        assertThat(target.longitude()).isEqualTo(77.5946);
    }
}
