package com.tomatolive.app;

import com.tomatolive.app.support.DelayClassificationTool;
import com.tomatolive.app.support.DelayClassificationTool.ClassificationResult;
import com.tomatolive.support.domain.model.DelayCategory;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DelayClassificationToolTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");

    @Test
    void classifiesRestaurantPreparationDelayWhenAcceptedExceedsSla() {
        ClassificationResult result = DelayClassificationTool.classify(
                "ACCEPTED",
                Map.of("ACCEPTED", NOW.minus(Duration.ofMinutes(25))),
                NOW);

        assertThat(result.category()).isEqualTo(DelayCategory.RESTAURANT_PREPARATION_DELAY);
        assertThat(result.elapsedMinutes()).isEqualTo(25L);
        assertThat(result.thresholdMinutes()).isEqualTo(20L);
    }

    @Test
    void classifiesRiderAllocationDelayWhenReadyExceedsSla() {
        ClassificationResult result = DelayClassificationTool.classify(
                "READY",
                Map.of("READY", NOW.minus(Duration.ofMinutes(12))),
                NOW);

        assertThat(result.category()).isEqualTo(DelayCategory.RIDER_ALLOCATION_DELAY);
        assertThat(result.elapsedMinutes()).isEqualTo(12L);
        assertThat(result.thresholdMinutes()).isEqualTo(10L);
    }

    @Test
    void classifiesRiderArrivalDelayWhenAssignedExceedsSla() {
        ClassificationResult result = DelayClassificationTool.classify(
                "ASSIGNED",
                Map.of("ASSIGNED", NOW.minus(Duration.ofMinutes(18))),
                NOW);

        assertThat(result.category()).isEqualTo(DelayCategory.RIDER_ARRIVAL_DELAY);
        assertThat(result.elapsedMinutes()).isEqualTo(18L);
        assertThat(result.thresholdMinutes()).isEqualTo(15L);
    }

    @Test
    void classifiesDeliveryDelayWhenPickedUpExceedsSla() {
        ClassificationResult result = DelayClassificationTool.classify(
                "PICKED_UP",
                Map.of("PICKED_UP", NOW.minus(Duration.ofMinutes(35))),
                NOW);

        assertThat(result.category()).isEqualTo(DelayCategory.DELIVERY_DELAY);
        assertThat(result.elapsedMinutes()).isEqualTo(35L);
        assertThat(result.thresholdMinutes()).isEqualTo(30L);
    }

    @Test
    void returnsNoneWhenWithinSlaOrCancelled() {
        ClassificationResult withinSla = DelayClassificationTool.classify(
                "READY",
                Map.of("READY", NOW.minus(Duration.ofMinutes(5))),
                NOW);
        ClassificationResult cancelled = DelayClassificationTool.classify("CANCELLED", Map.of(), NOW);

        assertThat(withinSla.category()).isEqualTo(DelayCategory.NONE);
        assertThat(cancelled.category()).isEqualTo(DelayCategory.NONE);
    }

    @Test
    void returnsUnknownWhenOperationalTimestampsAreMissing() {
        ClassificationResult missingPickedUp = DelayClassificationTool.classify("PICKED_UP", Map.of(), NOW);
        ClassificationResult missingReady = DelayClassificationTool.classify("READY", Map.of(), NOW);
        ClassificationResult missingAssigned = DelayClassificationTool.classify("ASSIGNED", Map.of(), NOW);
        ClassificationResult missingPrep = DelayClassificationTool.classify("PLACED", Map.of(), NOW);
        ClassificationResult unknownStatus = DelayClassificationTool.classify("MYSTERY", Map.of(), NOW);

        assertThat(missingPickedUp.category()).isEqualTo(DelayCategory.UNKNOWN);
        assertThat(missingReady.category()).isEqualTo(DelayCategory.UNKNOWN);
        assertThat(missingAssigned.category()).isEqualTo(DelayCategory.UNKNOWN);
        assertThat(missingPrep.category()).isEqualTo(DelayCategory.UNKNOWN);
        assertThat(unknownStatus.category()).isEqualTo(DelayCategory.UNKNOWN);
    }

    @Test
    void classifiesHistoricalDelaysOnDeliveredOrders() {
        Instant base = NOW.minus(Duration.ofHours(2));

        ClassificationResult deliveryDelay = DelayClassificationTool.classify(
                "DELIVERED",
                Map.of("PICKED_UP", base, "DELIVERED", base.plus(Duration.ofMinutes(40))),
                NOW);
        assertThat(deliveryDelay.category()).isEqualTo(DelayCategory.DELIVERY_DELAY);

        ClassificationResult arrivalDelay = DelayClassificationTool.classify(
                "DELIVERED",
                Map.of(
                        "ASSIGNED", base,
                        "PICKED_UP", base.plus(Duration.ofMinutes(20)),
                        "DELIVERED", base.plus(Duration.ofMinutes(35))),
                NOW);
        assertThat(arrivalDelay.category()).isEqualTo(DelayCategory.RIDER_ARRIVAL_DELAY);

        ClassificationResult allocationDelay = DelayClassificationTool.classify(
                "DELIVERED",
                Map.of(
                        "READY", base,
                        "ASSIGNED", base.plus(Duration.ofMinutes(15)),
                        "PICKED_UP", base.plus(Duration.ofMinutes(20)),
                        "DELIVERED", base.plus(Duration.ofMinutes(35))),
                NOW);
        assertThat(allocationDelay.category()).isEqualTo(DelayCategory.RIDER_ALLOCATION_DELAY);

        ClassificationResult prepDelay = DelayClassificationTool.classify(
                "DELIVERED",
                Map.of(
                        "ACCEPTED", base,
                        "READY", base.plus(Duration.ofMinutes(25)),
                        "ASSIGNED", base.plus(Duration.ofMinutes(30)),
                        "PICKED_UP", base.plus(Duration.ofMinutes(35)),
                        "DELIVERED", base.plus(Duration.ofMinutes(50))),
                NOW);
        assertThat(prepDelay.category()).isEqualTo(DelayCategory.RESTAURANT_PREPARATION_DELAY);

        ClassificationResult onTime = DelayClassificationTool.classify(
                "DELIVERED",
                Map.of(
                        "ACCEPTED", base,
                        "READY", base.plus(Duration.ofMinutes(10)),
                        "ASSIGNED", base.plus(Duration.ofMinutes(14)),
                        "PICKED_UP", base.plus(Duration.ofMinutes(20)),
                        "DELIVERED", base.plus(Duration.ofMinutes(35))),
                NOW);
        assertThat(onTime.category()).isEqualTo(DelayCategory.NONE);
    }
}
