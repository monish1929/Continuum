package tests;

import continuum.model.NodeCapacity;
import continuum.service.RebalancePlanner;

import java.util.List;

public class RebalancePlannerTest {

    public static void main(String[] args) {

        RebalancePlanner planner =
                new RebalancePlanner();

        // Test 1: Overloaded cluster
        List<NodeCapacity> capacities = List.of(

                new NodeCapacity("node-1", 100, 5),
                new NodeCapacity("node-2", 100, 60),
                new NodeCapacity("node-3", 100, 50),
                new NodeCapacity("node-4", 100, 80)
        );

        System.out.println("NODE CAPACITY");

        for (var node : capacities) {

            System.out.println(
                    node.nodeId() +
                            " | Available: " +
                            node.availablePercentage() + "%"
            );
        }

        var result = planner.plan(capacities);

        check(result.isPresent(),
                "Expected a rebalance plan");

        var plan = result.get();

        System.out.println("\nREBALANCE PLAN");

        System.out.println(
                "Source: " + plan.sourceNodeId());

        System.out.println(
                "Destination: " + plan.destinationNodeId());

        check(plan.sourceNodeId().equals("node-1"),
                "Incorrect source");

        check(plan.destinationNodeId().equals("node-4"),
                "Incorrect destination");

        System.out.println("Overloaded cluster test: PASSED");

        // Test 2: Healthy cluster
        var healthy = List.of(

                new NodeCapacity("node-1", 100, 50),
                new NodeCapacity("node-2", 100, 60),
                new NodeCapacity("node-3", 100, 70)
        );

        check(planner.plan(healthy).isEmpty(),
                "Unnecessary rebalancing");

        System.out.println("Healthy cluster test: PASSED");

        // Test 3: No suitable destination
        var full = List.of(

                new NodeCapacity("node-1", 100, 5),
                new NodeCapacity("node-2", 100, 10),
                new NodeCapacity("node-3", 100, 15)
        );

        check(planner.plan(full).isEmpty(),
                "Unsafe destination selected");

        System.out.println("Full cluster test: PASSED");

        // Test 4: Multiple overloaded nodes
        var multiple = List.of(

                new NodeCapacity("node-1", 100, 15),
                new NodeCapacity("node-2", 100, 3),
                new NodeCapacity("node-3", 100, 90),
                new NodeCapacity("node-4", 100, 70)
        );

        var secondPlan = planner.plan(multiple)
                .orElseThrow();

        check(secondPlan.sourceNodeId().equals("node-2"),
                "Incorrect overloaded node");

        check(secondPlan.destinationNodeId().equals("node-3"),
                "Incorrect destination node");

        System.out.println(
                "Multiple overloaded nodes test: PASSED");

        System.out.println(
                "\nALL REBALANCE PLANNER TESTS PASSED");
    }

    private static void check(
            boolean condition,
            String message) {

        if (!condition) {
            throw new AssertionError(message);
        }
    }
}