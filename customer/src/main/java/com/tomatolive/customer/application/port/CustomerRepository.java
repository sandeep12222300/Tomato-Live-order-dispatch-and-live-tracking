package com.tomatolive.customer.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.customer.domain.model.Customer;

import java.util.Optional;

/**
 * Outbound port: customer profile persistence.
 */
public interface CustomerRepository {

    Customer save(Customer customer);

    Optional<Customer> findById(EntityId id);

    Optional<Customer> findByUserId(EntityId userId);

    boolean existsByPhoneNumber(String phoneNumber);
}
