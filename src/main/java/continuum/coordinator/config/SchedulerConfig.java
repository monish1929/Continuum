package continuum.coordinator.config;

import continuum.service.StorageEngine;
import continuum.service.SelfHealingScheduler;
import continuum.service.RebalanceScheduler;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;

@Configuration
public class SchedulerConfig {

    // V5 - Automatic self-healing
    @Bean(
            initMethod = "start",
            destroyMethod = "close"
    )
    @DependsOn("keyManager")
    @ConditionalOnProperty(
            name = "continuum.healing.enabled",
            havingValue = "true"
    )
    public SelfHealingScheduler selfHealingScheduler(

            StorageEngine storageEngine,

            @Value("${continuum.healing.interval:30}")
            long intervalSeconds
    ) {

        return new SelfHealingScheduler(
                storageEngine,
                intervalSeconds
        );
    }

    // V6 - Automatic storage rebalancing
    @Bean(
            initMethod = "start",
            destroyMethod = "close"
    )
    @DependsOn("keyManager")
    @ConditionalOnProperty(
            name = "continuum.rebalance.enabled",
            havingValue = "true"
    )
    public RebalanceScheduler rebalanceScheduler(

            StorageEngine storageEngine,

            @Value("${continuum.rebalance.interval:60}")
            long intervalSeconds
    ) {

        return new RebalanceScheduler(
                storageEngine,
                intervalSeconds
        );
    }
}
