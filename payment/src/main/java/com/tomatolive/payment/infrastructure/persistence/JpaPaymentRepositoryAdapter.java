package com.tomatolive.payment.infrastructure.persistence;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.payment.application.port.PaymentRepository;
import com.tomatolive.payment.domain.model.Payment;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * JPA adapter implementing {@link PaymentRepository}.
 */
@Repository
public class JpaPaymentRepositoryAdapter implements PaymentRepository {

    private final SpringDataPaymentJpaRepository jpaRepository;

    public JpaPaymentRepositoryAdapter(SpringDataPaymentJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Payment save(Payment payment) {
        PaymentEntity saved = jpaRepository.save(toEntity(payment));
        return toDomain(saved);
    }

    @Override
    public Optional<Payment> findById(EntityId id) {
        return jpaRepository.findById(id.value()).map(JpaPaymentRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<Payment> findByOrderIdForUpdate(EntityId orderId) {
        return jpaRepository.findByOrderIdForUpdate(orderId.value()).map(JpaPaymentRepositoryAdapter::toDomain);
    }

    private static PaymentEntity toEntity(Payment payment) {
        return new PaymentEntity(
                payment.getId().value(),
                payment.getOrderId().value(),
                payment.getAmount(),
                payment.getCurrency(),
                payment.getStatus(),
                payment.getMethod(),
                payment.getProviderReference(),
                payment.getIdempotencyKey(),
                payment.getInitiatedAt(),
                payment.getCreatedAt(),
                payment.getUpdatedAt());
    }

    private static Payment toDomain(PaymentEntity entity) {
        return new Payment(
                EntityId.of(entity.getId()),
                EntityId.of(entity.getOrderId()),
                entity.getAmount(),
                entity.getCurrency(),
                entity.getStatus(),
                entity.getMethod(),
                entity.getProviderReference(),
                entity.getIdempotencyKey(),
                entity.getInitiatedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
