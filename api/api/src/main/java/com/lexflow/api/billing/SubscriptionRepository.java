package com.lexflow.api.billing;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface SubscriptionRepository extends JpaRepository<Subscription, Long> {
    Optional<Subscription> findByClienteStripe(String cliente);
}
