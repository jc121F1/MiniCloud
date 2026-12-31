package jc121f1.mc011;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.model.Statistics;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.auth.dao.Session;
import jc121f1.model.instance.dao.Instance;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.authz.exceptions.AuthorizationDeniedException;
import jc121f1.services.instance.metrics.UsageReader;
import jc121f1.services.instance.store.InstanceStore;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UsageReaderTest {
    @Test
    void measuresCpuDeltasAndBytesWithoutInventingMissingValues() throws Exception {
        var stats = new ObjectMapper().readValue("""
                {"cpu_stats":{"cpu_usage":{"total_usage":125},"system_cpu_usage":300,"online_cpus":4},
                 "precpu_stats":{"cpu_usage":{"total_usage":100},"system_cpu_usage":100},
                 "memory_stats":{"usage":5678}}
                """, Statistics.class);
        assertThat(UsageReader.convert(stats)).isEqualTo(new UsageReader.Usage(50.0, 5678L));
        assertThat(UsageReader.convert(new Statistics())).isEqualTo(new UsageReader.Usage(null, null));
    }

    @Test
    void denialPrecedesDockerAccess() {
        var docker = Mockito.mock(DockerClient.class);
        var store = Mockito.mock(InstanceStore.class);
        var denied = Mockito.mock(AuthorizationService.class, invocation -> {
            throw new AuthorizationDeniedException();
        });
        Mockito.when(store.get("i-x", true)).thenReturn(CompletableFuture.completedFuture(
                Optional.of(Instance.builder().id("i-x").accountId("a-other").build())));
        var reader = new UsageReader(docker, store, denied, Runnable::run);
        assertThatThrownBy(() -> reader.read(new AuthenticatedSession("a-me", "u-x", Session.SubjectType.USER),
                "i-x")).isInstanceOf(AuthorizationDeniedException.class);
        Mockito.verifyNoInteractions(docker);
    }
}
