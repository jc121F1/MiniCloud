package jc121f1.mc008;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.CreateContainerCmd;
import com.github.dockerjava.api.command.CreateContainerResponse;
import com.github.dockerjava.api.command.ListContainersCmd;
import com.github.dockerjava.api.model.HostConfig;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.instance.api.request.CreateInstanceRequest;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.docker.DockerEventListener;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.exceptions.ConflictException;
import jc121f1.services.instance.exceptions.ValidationException;
import jc121f1.services.instance.store.InstanceStore;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import software.amazon.awssdk.enhanced.dynamodb.TableSchema;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

class InstanceTypeTest {
    private static final AuthenticatedSession CALLER = new AuthenticatedSession("a", "u", Session.SubjectType.USER);
    private final InstanceStore store = Mockito.mock(InstanceStore.class);
    private final ComputeBackend backend = Mockito.mock(ComputeBackend.class);
    private final InstanceServiceImpl service = new InstanceServiceImpl(Clock.systemUTC(), backend,
            Mockito.mock(EventBus.class), store, Mockito.mock(AuthorizationService.class));

    private CreateInstanceRequest parse(String fields) throws Exception {
        return new ObjectMapper().readValue("{\"name\":\"app\"," + fields + "}", CreateInstanceRequest.class);
    }

    @Test
    void rejects_bad_sizes_and_tags_before_storage_or_compute() throws Exception {
        for (String fields : List.of("\"instanceType\":\"huge\"", "\"instanceType\":true", "\"cpu\":1",
                "\"instanceType\":\"small\",\"cpu\":1", "\"instanceType\":\"small\",\"memory\":256",
                "\"instanceType\":\"small\",\"cpu\":0", "\"instanceType\":\"small\",\"cpu\":\"1\"",
                "\"cpu\":1,\"memory\":64,\"tags\":{\"team\":false}",
                "\"cpu\":1,\"memory\":64,\"tags\":{\"team\":null}",
                "\"cpu\":1,\"memory\":64,\"tags\":{\"bad key\":\"x\"}",
                "\"cpu\":1,\"memory\":64,\"tags\":{\"api-key\":\"x\"}")) {
            var request = parse(fields);
            Assertions.assertThatThrownBy(() -> service.create(CALLER, request))
                    .as(fields).isInstanceOf(ValidationException.class);
        }
        Mockito.verifyNoInteractions(store, backend);
    }

    @ParameterizedTest
    @CsvSource({"small,1,256", "medium,2,512", "large,4,1024"})
    void named_launch_round_trips_and_replay_checks_original_intent(String type, int cpu, int memory) throws Exception {
        var request = parse("\"instanceType\":\"" + type + "\",\"tags\":{\"team\":\"atlas\"},\"clientToken\":\"t\"");
        Mockito.when(store.getByClientToken("a", "t")).thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        Mockito.when(store.create(Mockito.any())).thenAnswer(call -> CompletableFuture.completedFuture(call.getArgument(0)));
        Mockito.when(backend.create(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(backend.start(Mockito.any())).thenReturn(CompletableFuture.completedFuture(null));
        Mockito.when(store.update(Mockito.any(), Mockito.any()))
                .thenAnswer(call -> CompletableFuture.completedFuture(call.getArgument(1)));
        Instance created = service.create(CALLER, request);
        var schema = TableSchema.fromImmutableClass(Instance.class);
        Instance row = schema.mapToItem(schema.itemToMap(created, true));
        Assertions.assertThat(row.instanceType()).isEqualTo(type);
        Assertions.assertThat(row.tags()).containsExactlyEntriesOf(Map.of("team", "atlas"));
        Assertions.assertThat(row.cpu()).isEqualTo(cpu);
        Assertions.assertThat(row.memory()).isEqualTo(memory);
        Mockito.when(store.getByClientToken("a", "t")).thenReturn(CompletableFuture.completedFuture(Optional.of(row)));
        Assertions.assertThat(service.create(CALLER, request).id()).isEqualTo(row.id());
        for (var changed : List.of(request.toBuilder().instanceType(type.equals("small") ? "medium" : "small").build(),
                request.toBuilder().instanceType(null).cpu(cpu).memory(memory).build(),
                request.toBuilder().tags(Map.of("team", "other")).build())) {
            Assertions.assertThatThrownBy(() -> service.create(CALLER, changed)).isInstanceOf(ConflictException.class);
        }
        Mockito.verify(backend).create(Mockito.any());
    }

    @Test
    void docker_keeps_ownership_label_and_sets_effective_limits() throws Exception {
        DockerClient client = Mockito.mock(DockerClient.class);
        var list = Mockito.mock(ListContainersCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(client.listContainersCmd()).thenReturn(list);
        Mockito.when(list.exec()).thenReturn(List.of());
        var create = Mockito.mock(CreateContainerCmd.class, Mockito.RETURNS_SELF);
        Mockito.when(client.createContainerCmd(Instance.LEGACY_IMAGE)).thenReturn(create);
        var response = new CreateContainerResponse();
        response.setId("container");
        Mockito.when(create.exec()).thenReturn(response);
        var instance = Instance.builder().id("i-test").instanceType("medium").cpu(2).memory(512)
                .tags(Map.of("minicloud.instance-id", "tag")).build();
        try (var docker = new DockerComputeBackend(client, Mockito.mock(DockerEventListener.class),
                Mockito.mock(EventBus.class), Runnable::run)) {
            docker.initialize();
            docker.create(instance).join();
        }
        Mockito.verify(create).withLabels(Map.of("minicloud.instance-id", "i-test", "minicloud.tag.minicloud.instance-id", "tag"));
        var host = ArgumentCaptor.forClass(HostConfig.class);
        Mockito.verify(create).withHostConfig(host.capture());
        Assertions.assertThat(host.getValue().getNanoCPUs()).isEqualTo(2_000_000_000L);
        Assertions.assertThat(host.getValue().getMemory()).isEqualTo(512L * 1024 * 1024);
    }
}
