package jc121f1.mc011;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.command.StatsCmd;
import com.github.dockerjava.api.model.Container;
import com.github.dockerjava.api.model.Statistics;
import jc121f1.common.validation.RequestValidator;
import jc121f1.dagger.ServiceModule;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.instance.InstanceState;
import jc121f1.model.instance.api.request.GetInstanceRequest;
import jc121f1.model.instance.dao.Instance;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.docker.DockerEventListener;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.metrics.UsageReader;
import jc121f1.services.instance.store.InstanceStore;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class SlowStatsTest {
    @Test
    void deleteCompletesWhileAllFourDockerStatsCallsAreBlocked() throws Exception {
        var caller = new AuthenticatedSession("a-me", "u-me", Session.SubjectType.USER);
        var row = Instance.builder().id("i-123").accountId("a-me").state(InstanceState.RUNNING).build();
        var store = Mockito.mock(InstanceStore.class);
        Mockito.when(store.get(row.id(), true)).thenReturn(CompletableFuture.completedFuture(Optional.of(row)));
        Mockito.when(store.update(Mockito.eq(row), Mockito.any()))
                .thenAnswer(call -> CompletableFuture.completedFuture(call.getArgument(1)));
        Mockito.when(store.delete(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        var auth = Mockito.mock(AuthorizationService.class);
        var events = Mockito.mock(EventBus.class);
        var docker = Mockito.mock(DockerClient.class, Mockito.RETURNS_DEEP_STUBS);
        var labels = Map.of(DockerComputeBackend.INSTANCE_LABEL_KEY, row.id());
        var container = Mockito.mock(Container.class);
        Mockito.when(container.getId()).thenReturn("container");
        Mockito.when(container.getNames()).thenReturn(new String[]{"MiniCloud-" + row.id()});
        Mockito.when(container.getLabels()).thenReturn(labels);
        Mockito.when(container.getState()).thenReturn("running");
        Mockito.when(docker.listContainersCmd().withShowAll(true).exec()).thenReturn(List.of(container));
        Mockito.when(docker.infoCmd().exec().getCGroupDriver()).thenReturn("systemd");
        Mockito.when(docker.infoCmd().exec().getMemoryLimit()).thenReturn(true);
        var inspection = docker.inspectContainerCmd("MiniCloud-" + row.id()).exec();
        Mockito.when(inspection.getConfig().getLabels()).thenReturn(labels);
        Mockito.when(inspection.getState().getRunning()).thenReturn(true);
        Mockito.when(inspection.getId()).thenReturn("container");
        var removal = docker.removeContainerCmd("container").withForce(true);
        StatsCmd stats = docker.statsCmd("container").withNoStream(true);
        var entered = new CountDownLatch(4);
        var release = new CountDownLatch(1);
        Mockito.doAnswer(call -> {
            ResultCallback<Statistics> callback = call.getArgument(0);
            entered.countDown();
            if (release.await(15, TimeUnit.SECONDS)) {
                callback.onNext(new Statistics());
            }
            return callback;
        }).when(stats).exec(Mockito.any());

        try (var resources = new RuntimeResources(); var requests = Executors.newVirtualThreadPerTaskExecutor()) {
            var workers = ServiceModule.executor(resources);
            var reader = new UsageReader(docker, store, auth, workers);
            try (var backend = new DockerComputeBackend(docker, Mockito.mock(DockerEventListener.class),
                    events, workers)) {
                backend.initialize();
                var service = new InstanceServiceImpl(ServiceModule.clock(), backend, events, store, auth);
                // Keep one-time validation provider initialization outside the lifecycle deadline.
                RequestValidator.validate(new GetInstanceRequest(row.id(), null));
                try {
                    var samples = IntStream.range(0, 4)
                            .mapToObj(i -> requests.submit(() -> reader.read(caller, row.id()))).toList();
                    assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                    requests.submit(() -> service.deleteById(caller, row.id())).get(2, TimeUnit.SECONDS);
                    Mockito.verify(removal).exec();
                    Mockito.verify(store).delete(Mockito.argThat(item -> item.state() == InstanceState.DELETING));
                    assertThat(samples).noneMatch(java.util.concurrent.Future::isDone);
                    for (var sample : samples) {
                        assertThat(sample.get(5, TimeUnit.SECONDS)).isEqualTo(new UsageReader.Usage(null, null));
                    }
                } finally {
                    release.countDown();
                }
            }
        }
    }
}
