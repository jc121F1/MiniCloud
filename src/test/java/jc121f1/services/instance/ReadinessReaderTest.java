package jc121f1.services.instance;

import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.ReadinessReason;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.store.InstanceStore;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

class ReadinessReaderTest {
    private final DockerComputeBackend docker = Mockito.mock();
    private final InstanceStore store = Mockito.mock();
    private final ReadinessReader reader = new ReadinessReader(docker, store);
    private final Instance running = Instance.builder().id("i-1").accountId("a-1")
            .revision(2L).state(InstanceState.RUNNING).build();

    @org.junit.jupiter.api.BeforeEach
    void stableMapping() {
        Mockito.when(docker.readinessGuard(Mockito.anyString())).thenReturn(() -> true);
    }

    @Test
    void lifecycleAndDeliberateStopTakePrecedenceOverDockerHealth() {
        var starting = running.toBuilder().id("i-start").state(InstanceState.STARTING).build();
        var stopped = running.toBuilder().state(InstanceState.STOPPED).stopRequested(true).build();
        var missing = running.toBuilder().id("i-lost").state(InstanceState.MISSING).build();
        var values = reader.read(List.of(starting, stopped, missing));
        Assertions.assertThat(values).extracting(Instance::readinessReason).containsExactly("STARTING", "STOPPED", "FAILED");
        Assertions.assertThat(values).extracting(Instance::readiness).containsOnly("NOT_READY");
        Mockito.verifyNoInteractions(docker);
    }

    @Test
    void healthyRequiresMatchingCurrentRevisionAndARealCheck() {
        Mockito.when(docker.inspectReadiness(running)).thenReturn(ReadinessReason.HEALTHY,
                ReadinessReason.HEALTHY, ReadinessReason.NO_HEALTH_CHECK, ReadinessReason.UNHEALTHY);
        Mockito.when(store.get(running.id(), true)).thenReturn(CompletableFuture.completedFuture(Optional.of(running)))
                .thenReturn(CompletableFuture.completedFuture(Optional.of(
                        running.toBuilder().revision(3L).state(InstanceState.STOPPED).build())));
        Assertions.assertThat(reader.read(List.of(running)).getFirst().readiness()).isEqualTo("READY");
        Assertions.assertThat(reader.read(List.of(running)).getFirst().readiness()).isEqualTo("UNKNOWN");
        Assertions.assertThat(reader.read(List.of(running)).getFirst().readinessReason()).isEqualTo("NO_HEALTH_CHECK");
        Assertions.assertThat(reader.read(List.of(running)).getFirst().readiness()).isEqualTo("NOT_READY");
    }

    @Test
    void outageHasOneDeadlineForTheWholeListAndNoUnboundedWorkerGrowth() throws Exception {
        var rows = java.util.stream.IntStream.range(0, 20)
                .mapToObj(id -> running.toBuilder().id("i-" + id).build()).toList();
        CountDownLatch release = new CountDownLatch(1);
        Mockito.when(docker.inspectReadiness(Mockito.any())).thenAnswer(call -> {
            release.await(5, TimeUnit.SECONDS);
            return ReadinessReason.HEALTHY;
        });
        try {
            var result = CompletableFuture.supplyAsync(() -> reader.read(rows)).get(3, TimeUnit.SECONDS);
            Assertions.assertThat(result).extracting(Instance::readiness).containsOnly("UNKNOWN");
            Mockito.verify(docker, Mockito.atMost(8)).inspectReadiness(Mockito.any());
        } finally {
            release.countDown();
        }
    }

    @Test
    void overlappingHealthEventInvalidatesDelayedObservation() throws Exception {
        CountDownLatch inspecting = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Mockito.when(docker.inspectReadiness(running)).thenAnswer(call -> {
            inspecting.countDown();
            release.await(3, TimeUnit.SECONDS);
            return ReadinessReason.HEALTHY;
        });
        Mockito.when(store.get(running.id(), true)).thenReturn(CompletableFuture.completedFuture(Optional.of(running)));
        var response = CompletableFuture.supplyAsync(() -> reader.read(List.of(running)));
        Assertions.assertThat(inspecting.await(2, TimeUnit.SECONDS)).isTrue();
        reader.invalidate(running.id());
        release.countDown();
        Assertions.assertThat(response.get(2, TimeUnit.SECONDS).getFirst().readiness()).isEqualTo("UNKNOWN");
    }
}
