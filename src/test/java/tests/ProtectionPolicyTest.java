package tests;

import continuum.model.ProtectionPolicy;
import continuum.model.StorageStrategy;
import continuum.service.ProtectionPolicyResolver;

public class ProtectionPolicyTest {

    public static void main(String[] args) {

        ProtectionPolicyResolver resolver =
                new ProtectionPolicyResolver();

        for (ProtectionPolicy policy :
                ProtectionPolicy.values()) {

            var plan = resolver.resolve(policy);

            System.out.println("----------------------");

            System.out.println("Policy: " + policy);

            System.out.println("Strategy: " +
                    plan.strategy());

            System.out.println("Replication factor: " +
                    plan.replicationFactor());

            System.out.println("Parity count: " +
                    plan.parityCount());

            System.out.println("Required nodes: " +
                    plan.requiredNodes());

            boolean valid = switch (policy) {

                case HIGH ->
                        plan.strategy() == StorageStrategy.REPLICATION
                                && plan.replicationFactor() == 3
                                && plan.requiredNodes() == 3;

                case MEDIUM ->
                        plan.strategy() == StorageStrategy.ERASURE_CODING
                                && plan.parityCount() == 2
                                && plan.requiredNodes() == 4;

                case LOW ->
                        plan.strategy() == StorageStrategy.ERASURE_CODING
                                && plan.parityCount() == 1
                                && plan.requiredNodes() == 3;
            };

            if (!valid) {
                throw new AssertionError(
                        "Incorrect plan for " + policy);
            }
        }

        System.out.println(
                "\nPROTECTION POLICY TEST PASSED");
    }
}