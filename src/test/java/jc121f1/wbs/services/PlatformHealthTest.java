package jc121f1.wbs.services;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.command.PingCmd;
import io.javalin.http.Context;
import io.javalin.http.HandlerType;
import jc121f1.services.instance.exceptions.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jc121f1.dagger.instance.InstanceWebServiceComponent;
import jc121f1.services.instance.store.InstanceStore;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;
import jc121f1.wbs.handlers.RootHandler;
import jc121f1.wbs.handlers.auth.AuthenticateHandler;
import jc121f1.wbs.handlers.instance.InstanceHandlers;
import org.assertj.core.api.Assertions;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

class PlatformHealthTest {
    @Test
    void timeoutDoesNotQueueAnotherProbe() {
        var gate = new CompletableFuture<Void>();
        var calls = new AtomicInteger();
        var health = new PlatformHealth(() -> {
            calls.incrementAndGet();
            gate.join();
        });
        try {
            Assertions.assertThat(health.ready(100)).isFalse();
            // A later caller must not restart the deadline on the original dependency checks.
            CompletableFuture.delayedExecutor(150, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .execute(() -> gate.complete(null));
            Assertions.assertThat(health.ready(1000)).isFalse();
            Assertions.assertThat(calls.get()).isOne();
        } finally {
            gate.complete(null);
        }
        Awaitility.await().atMost(Duration.ofSeconds(3)).until(() -> health.ready(1000));
        Assertions.assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void onlyALocalGetWithTheDedicatedRoleMaySkipSessionLookup() {
        Context context = Mockito.mock();
        HttpServletRequest request = Mockito.mock();
        Mockito.when(context.req()).thenReturn(request);
        Mockito.when(context.method()).thenReturn(HandlerType.GET);
        Mockito.when(context.routeRoles()).thenReturn(Set.of(PlatformHealth.Probe.LOCAL));
        Mockito.when(request.getRemoteAddr()).thenReturn("192.0.2.1");
        Assertions.assertThat(PlatformHealth.localProbe(context)).isFalse();
        Mockito.when(request.getRemoteAddr()).thenReturn("::1");
        Assertions.assertThat(PlatformHealth.localProbe(context)).isTrue();
        Mockito.when(context.method()).thenReturn(HandlerType.POST);
        Assertions.assertThat(PlatformHealth.localProbe(context)).isFalse();
        Mockito.when(context.method()).thenReturn(HandlerType.GET);
        Mockito.when(context.routeRoles()).thenReturn(Set.of());
        Assertions.assertThat(PlatformHealth.localProbe(context)).isFalse();
    }

    @Test
    void failuresAreSanitizedAndRecoveryRequiresNoRestart() throws Exception {
        InstanceWebServiceComponent component = Mockito.mock();
        DockerClient docker = Mockito.mock();
        PingCmd ping = Mockito.mock();
        InstanceStore store = Mockito.mock();
        AuthenticateHandler authenticate = Mockito.mock();
        Mockito.when(component.disableJmDNS()).thenReturn(true);
        Mockito.when(component.exceptionMapper()).thenReturn(new MiniCloudExceptionMapper());
        Mockito.when(component.rootHandler()).thenReturn(new RootHandler());
        Mockito.when(component.instanceHandlers()).thenReturn(Mockito.mock(InstanceHandlers.class));
        Mockito.when(component.authenticateHandler()).thenReturn(authenticate);
        Mockito.doThrow(new UnauthorizedException("Authentication required")).when(authenticate).handle(Mockito.any());
        Mockito.when(component.instanceStore()).thenReturn(store);
        Mockito.when(component.dockerClient()).thenReturn(docker);
        Mockito.when(docker.pingCmd()).thenReturn(ping);
        Mockito.doThrow(new IllegalStateException("internal-docker")).doAnswer(call -> null).when(ping).exec();
        Mockito.when(store.get("platform-health-probe", true))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("internal-db")))
                .thenReturn(CompletableFuture.completedFuture(Optional.empty()));
        var app = new InstanceWebService(component).create().start(0);
        try (var client = HttpClient.newHttpClient()) {
            String url = "http://127.0.0.1:" + app.port();
            for (int expected : new int[]{503, 503, 200}) {
                var request = HttpRequest.newBuilder(URI.create(url + "/health")).timeout(Duration.ofSeconds(5)).build();
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                Assertions.assertThat(response.statusCode()).isEqualTo(expected);
                Assertions.assertThat(response.body()).contains("\"live\":true", "\"ready\":" + (expected == 200))
                        .doesNotContain("internal");
            }
            Mockito.verifyNoInteractions(authenticate);
            for (String path : new String[]{"/", "/instances", "/v1/instances"}) {
                var request = HttpRequest.newBuilder(URI.create(url + path)).timeout(Duration.ofSeconds(5)).build();
                Assertions.assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode())
                        .isEqualTo(401);
            }
            Mockito.verify(authenticate, Mockito.times(3)).handle(Mockito.any());
        } finally {
            app.stop();
        }
    }
}
