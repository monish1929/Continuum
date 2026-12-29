package continuum.service;

import continuum.model.ProtectionPlan;
import continuum.model.ProtectionPolicy;
import continuum.model.StorageStrategy;

public class ProtectionPolicyResolver {

    public ProtectionPlan resolve(ProtectionPolicy policy) {

        if (policy == null) {
            throw new IllegalArgumentException(
                    "Protection policy is required");
        }

        return switch (policy) {

            case HIGH -> new ProtectionPlan(
                    StorageStrategy.REPLICATION,
                    3,
                    0
            );

            case MEDIUM -> new ProtectionPlan(
                    StorageStrategy.ERASURE_CODING,
                    1,
                    2
            );

            case LOW -> new ProtectionPlan(
                    StorageStrategy.ERASURE_CODING,
                    1,
                    1
            );
        };
    }
}
