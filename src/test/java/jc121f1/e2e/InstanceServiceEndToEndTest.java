package jc121f1.e2e;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.Statistics;
import io.javalin.Javalin;
import jc121f1.annotations.MiniCloudTest;
import jc121f1.dagger.auth.AuthWebServiceComponent;
import jc121f1.dagger.auth.DaggerAuthWebServiceComponent;
import jc121f1.dagger.instance.DaggerInstanceWebServiceComponent;
import jc121f1.dagger.instance.InstanceWebServiceComponent;
import jc121f1.minicloud.client.ApiClient;
import jc121f1.minicloud.client.ApiException;
import jc121f1.minicloud.client.ApiResponse;
import jc121f1.minicloud.client.api.DefaultApi;
import jc121f1.minicloud.client.api.InstanceApi;
import jc121f1.minicloud.client.api.UserApi;
import jc121f1.minicloud.client.model.CreateInstanceRequest;
import jc121f1.minicloud.client.model.CreateUserRequest;
import jc121f1.minicloud.client.model.DeleteInstanceRequest;
import jc121f1.minicloud.client.model.GetInstanceRequest;
import jc121f1.minicloud.client.model.Instance;
import jc121f1.minicloud.client.model.InstanceState;
import jc121f1.minicloud.client.model.LoginRequest;
import jc121f1.minicloud.client.model.StartInstanceRequest;
import jc121f1.minicloud.client.model.StopInstanceRequest;
import jc121f1.wbs.services.AuthWebService;
import jc121f1.wbs.services.InstanceWebService;
import lombok.SneakyThrows;
import org.assertj.core.api.Assertions;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.ClassOrderer;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestClassOrder;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@MiniCloudTest
@EnabledIfEnvironmentVariable(named = "DynamoDbLocalAvailable", matches = "True")
@EnabledIfEnvironmentVariable(named = "DockerE2EAvailable", matches = "True")
@TestClassOrder(ClassOrderer.OrderAnnotation.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InstanceServiceEndToEndTest {
    private static final Duration ASYNC_OPERATION_TIMEOUT = Duration.ofMinutes(2);
    private static final Duration ASYNC_OPERATION_POLL_INTERVAL = Duration.ofSeconds(1);

    private Javalin webService;
    private Javalin authWebService;

    private String instanceId;
    private Instance createdInstance;

    private DockerClient dockerClient;
    private InstanceApi instanceApi;
    private DefaultApi metricsApi;

    @BeforeAll void beforeAll() {
        InstanceWebServiceComponent component = DaggerInstanceWebServiceComponent.create();
        dockerClient = component.dockerClient();

        String bearerToken = setupAuth();
        component.storeInitializer().initialize();
        component.initializableInstanceStore().initialize().join();
        component.computeBackend().initialize();
        component.managedInstanceService().initialize();
        webService = new InstanceWebService(component).create();
        webService.start(0);

        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri("http://localhost:" + webService.port());
        apiClient.setRequestInterceptor(request -> request.header("Authorization", "Bearer " + bearerToken));
        instanceApi = new InstanceApi(apiClient);
        metricsApi = new DefaultApi(apiClient);
    }

    @AfterAll void afterAll() {
        try {
            if (webService != null) {
                webService.stop();
            }
        } finally {
            if (authWebService != null) {
                authWebService.stop();
            }
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(10)
    @Nested class CreateInstanceBlock {
        ApiResponse<Instance> createResponse;

        @SneakyThrows
        @BeforeAll void setup() {
            createResponse = instanceApi.createInstanceWithHttpInfo(
                    new CreateInstanceRequest().cpu(2).memory(8).name("e2e-instance")
            );
            createdInstance = createResponse.getData();

            instanceId = createdInstance.getId();
        }

        @Order(11)
        @Test void It_should_return_200() {
            Assertions.assertThat(createResponse.getStatusCode())
                    .isEqualTo(200);
        }

        @Order(12)
        @Test void It_should_return_expected_instance() {

            Assertions.assertThat(instanceId)
                    .startsWith("i-");

            Assertions.assertThat(createdInstance.getName())
                    .isEqualTo("e2e-instance");

            Assertions.assertThat(createdInstance.getCpu())
                    .isEqualTo(2);

            Assertions.assertThat(createdInstance.getMemory())
                    .isEqualTo(8);
        }

        @Order(13)
        @Test void Instance_should_become_running() {
            assertInstanceStateEventually(InstanceState.RUNNING);
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(15)
    @Nested class DuplicateInstanceBlock {
        @Test void It_should_reject_a_duplicate_name() {
            Assertions.assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> instanceApi.createInstance(
                            new CreateInstanceRequest().cpu(2).memory(8).name("e2e-instance")))
                    .satisfies(exception -> Assertions.assertThat(exception.getCode())
                            .isBetween(400, 599));
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(20)
    @Nested class ListInstanceBlock {
        ApiResponse<List<Instance>> listResponse;

        @SneakyThrows
        @BeforeAll void setup() {
            listResponse = instanceApi.listInstancesWithHttpInfo();
        }

        @Order(21)
        @Test void It_should_return_200() {
            Assertions.assertThat(listResponse.getStatusCode())
                    .isEqualTo(200);
        }

        @Order(22)
        @SneakyThrows
        @Test void It_should_return_created_instance() {
            List<Instance> instances = listResponse.getData();

            Assertions.assertThat(instances)
                    .anyMatch(instance ->
                            instance.getId().equals(instanceId)
                    );
        }

    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(30)
    @Nested class DescribeInstanceBlock {
        ApiResponse<Instance> describeResponse;

        @SneakyThrows
        @BeforeAll void setup() {
            describeResponse = instanceApi.describeInstanceWithHttpInfo(
                    new GetInstanceRequest().instanceId(instanceId)
            );
        }

        @Order(31)
        @Test void It_should_return_200() {
            Assertions.assertThat(describeResponse.getStatusCode())
                    .isEqualTo(200);
        }

        @Order(32)
        @SneakyThrows
        @Test void It_should_return_created_instance() {
            Instance described = describeResponse.getData();

            assertInstanceEqualExceptState(described, createdInstance);
        }

        @Order(33)
        @SneakyThrows
        @Test void It_should_find_the_created_instance_by_name() {
            ApiResponse<Instance> response = instanceApi.describeInstanceWithHttpInfo(
                    new GetInstanceRequest().name("e2e-instance")
            );

            Assertions.assertThat(response.getStatusCode()).isEqualTo(200);
            Assertions.assertThat(response.getData().getId()).isEqualTo(instanceId);
        }

        @Order(34)
        @Test void It_should_reject_a_request_without_an_identifier() {
            Assertions.assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> instanceApi.describeInstance(new GetInstanceRequest()))
                    .satisfies(exception -> Assertions.assertThat(exception.getCode())
                            .isBetween(400, 599));
        }

        @Order(35)
        @Test void It_should_reject_an_unknown_identifier() {
            Assertions.assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> instanceApi.describeInstance(
                            new GetInstanceRequest().instanceId("i-does-not-exist")))
                    .satisfies(exception -> Assertions.assertThat(exception.getCode())
                            .isBetween(400, 599));
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(40)
    @Nested class WaitUntilRunningBlock {
        @Test void Instance_should_become_running() {
            assertInstanceStateEventually(InstanceState.RUNNING);
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(50)
    @Nested class StopInstanceBlock {
        ApiResponse<Instance> stopResponse;
        Instance stoppingInstance;

        @SneakyThrows
        @BeforeAll void setup() {
            stopResponse = instanceApi.stopInstanceWithHttpInfo(
                    new StopInstanceRequest().instanceId(instanceId)
            );
            stoppingInstance = stopResponse.getData();
        }

        @Order(51)
        @Test void It_should_return_200() {
            Assertions.assertThat(stopResponse.getStatusCode()).isEqualTo(200);
        }

        @Order(52)
        @Test void It_should_return_stopping_instance() {
            Assertions.assertThat(stoppingInstance.getState()).isEqualTo(InstanceState.STOPPING);
        }

        @Order(53)
        @SneakyThrows
        @Test void Instance_should_become_stopped() {
            assertInstanceStateEventually(InstanceState.STOPPED);
            Instance stopped = instanceApi.describeInstance(new GetInstanceRequest().instanceId(instanceId));
            Assertions.assertThat(stopped.getReadiness()).isEqualTo("NOT_READY");
            Assertions.assertThat(stopped.getReadinessReason()).isEqualTo("STOPPED");
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(60)
    @Nested class StartInstanceBlock {
        ApiResponse<Instance> startResponse;
        Instance startingInstance;

        @SneakyThrows
        @BeforeAll void setup() {
            startResponse = instanceApi.startInstanceWithHttpInfo(
                    new StartInstanceRequest().instanceId(instanceId)
            );
            startingInstance = startResponse.getData();
        }

        @Order(61)
        @Test void It_should_return_200() {
            Assertions.assertThat(startResponse.getStatusCode()).isEqualTo(200);
        }

        @Order(62)
        @Test void It_should_return_starting_instance() {
            Assertions.assertThat(startingInstance.getState()).isEqualTo(InstanceState.STARTING);
        }

        @Order(63)
        @Test void It_should_become_running() {
            assertInstanceStateEventually(InstanceState.RUNNING);
        }

        @Order(64)
        @Test void It_should_reject_starting_an_already_running_instance() {
            Assertions.assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> instanceApi.startInstance(new StartInstanceRequest().instanceId(instanceId)))
                    .satisfies(exception -> Assertions.assertThat(exception.getCode())
                            .isBetween(400, 599));
        }
    }

    @TestInstance(TestInstance.Lifecycle.PER_CLASS)
    @TestMethodOrder(MethodOrderer.OrderAnnotation.class)
    @Order(70)
    @Nested class DeleteInstanceBlock {
        ApiResponse<Instance> deleteResponse;
        @SneakyThrows
        @BeforeAll void setup() {
            deleteResponse = instanceApi.deleteInstanceWithHttpInfo(
                    new DeleteInstanceRequest().instanceId(instanceId)
            );
        }

        @Order(71)
        @Test void It_should_return_200() {
            Assertions.assertThat(deleteResponse.getStatusCode()).isEqualTo(200);
        }

        @Order(72)
        @Test void It_should_delete_instance() {
            assertInstanceDeletedEventually();
        }

        @Order(73)
        @Test void It_should_no_longer_be_describable() {
            Assertions.assertThatExceptionOfType(ApiException.class)
                    .isThrownBy(() -> instanceApi.describeInstance(new GetInstanceRequest().instanceId(instanceId)))
                    .satisfies(exception -> Assertions.assertThat(exception.getCode())
                            .isBetween(400, 599));
        }

        @Order(74)
        @Test void It_should_remove_the_container() {
            Awaitility.await("container for " + instanceId + " to be removed")
                    .atMost(ASYNC_OPERATION_TIMEOUT)
                    .pollInterval(ASYNC_OPERATION_POLL_INTERVAL)
                    .untilAsserted(() -> Assertions.assertThat(
                                    dockerClient.listContainersCmd().withShowAll(true).exec()
                            )
                            .as("all Docker container names")
                            .noneMatch(container -> container.getNames() != null
                                    && java.util.Arrays.stream(container.getNames())
                                    .anyMatch(name -> name.equals("/MiniCloud-" + instanceId))));
        }
    }

    @Order(80)
    @Nested class LaunchConfigurationBlock {
        @Test
        void containerReceivesLiteralArgumentsEnvironmentAndLinuxLimits() throws Exception {
            String command = "printf '%s|%s|%s\\n' \"$1\" \"$2\" \"$BUILD_NAME\"; "
                    + "cat /sys/fs/cgroup/cpu.max /sys/fs/cgroup/memory.max; exec sleep infinity";
            var request = new CreateInstanceRequest().cpu(1).memory(32).name("limits-" + UUID.randomUUID())
                    .command("/bin/sh").args(List.of("-c", command, "fixture", "two words", "$literal"))
                    .env(java.util.Map.of("BUILD_NAME", "local"));
            instanceId = instanceApi.createInstance(request).getId();
            try {
                assertInstanceStateEventually(InstanceState.RUNNING);
                var inspected = dockerClient.inspectContainerCmd("MiniCloud-" + instanceId).exec();
                Assertions.assertThat(inspected.getHostConfig().getNanoCPUs()).isEqualTo(1_000_000_000L);
                Assertions.assertThat(inspected.getHostConfig().getMemory()).isEqualTo(32L * 1024 * 1024);
                StringBuilder output = new StringBuilder();
                try (var callback = new ResultCallback.Adapter<Frame>() {
                    @Override
                    public void onNext(Frame frame) {
                        output.append(new String(frame.getPayload(), StandardCharsets.UTF_8));
                    }
                }) {
                    dockerClient.logContainerCmd(inspected.getId()).withStdOut(true).withFollowStream(false)
                            .exec(callback);
                    Assertions.assertThat(callback.awaitCompletion(15, TimeUnit.SECONDS)).isTrue();
                }
                Assertions.assertThat(output.toString()).contains("two words|$literal|local");
                var info = dockerClient.infoCmd().exec();
                boolean cgroupV2 = "2".equals(info.getCGroupVersion()) && !"none".equals(info.getCGroupDriver());
                if (cgroupV2 || Boolean.parseBoolean(System.getenv("GITHUB_ACTIONS"))) {
                    Assertions.assertThat(output.toString()).contains("100000 100000\n33554432\n");
                    System.out.println("Verified Linux cgroup v2 limits of one CPU and 32 MiB");
                } else {
                    System.out.println("HostConfig checked. Kernel enforcement needs a cgroup v2 driver.");
                }
            } finally {
                instanceApi.deleteInstanceWithHttpInfo(new DeleteInstanceRequest().instanceId(instanceId));
            }
        }
    }

    @Order(85)
    @Nested class MetricsBlock {
        @Test
        void authorizedUsageTracksAnIndependentDockerSample() throws Exception {
            var info = dockerClient.infoCmd().exec();
            boolean isolated = ("systemd".equals(info.getCGroupDriver()) || "cgroupfs".equals(info.getCGroupDriver()))
                    && Boolean.TRUE.equals(info.getMemoryLimit());
            if (Boolean.parseBoolean(System.getenv("GITHUB_ACTIONS"))) {
                Assertions.assertThat(isolated).as("CI must provide per-container accounting").isTrue();
            }
            org.junit.jupiter.api.Assumptions.assumeTrue(isolated, "No per-container cgroup accounting");

            // A bounded single busy thread with a stable 8 MiB tmpfs allocation. No published port.
            var request = new CreateInstanceRequest().name("usage-" + UUID.randomUUID()).cpu(1).memory(32)
                    .command("/bin/sh").args(List.of("-ec", "dd if=/dev/zero of=/dev/shm/load bs=1024 count=8192; "
                            + "exec /bin/busybox timeout 45 /bin/sh -c 'while :; do :; done'"));
            instanceId = instanceApi.createInstance(request).getId();
            try {
                assertInstanceStateEventually(InstanceState.RUNNING);
                String id = dockerClient.inspectContainerCmd("MiniCloud-" + instanceId).exec().getId();
                var samples = new java.util.concurrent.LinkedBlockingQueue<Statistics>();
                try (var callback = new ResultCallback.Adapter<Statistics>() {
                    @Override
                    public void onNext(Statistics stats) {
                        samples.offer(stats);
                    }
                }) {
                    dockerClient.statsCmd(id).withNoStream(false).exec(callback);
                    var before = samples.poll(10, TimeUnit.SECONDS);
                    Assertions.assertThat(before).isNotNull();
                    var usage = metricsApi.metrics(instanceId);
                    var after = samples.poll(10, TimeUnit.SECONDS);
                    Assertions.assertThat(after).isNotNull();
                    var start = before.getCpuStats();
                    var finish = after.getCpuStats();
                    long consumed = finish.getCpuUsage().getTotalUsage() - start.getCpuUsage().getTotalUsage();
                    long total = finish.getSystemCpuUsage() - start.getSystemCpuUsage();
                    Assertions.assertThat(total).isPositive();
                    double percent = 100.0 * consumed * finish.getOnlineCpus() / total;
                    long bytes = after.getMemoryStats().getUsage();
                    // Sampling windows can differ by a scheduler tick or a page allocation.
                    Assertions.assertThat(percent).isPositive();
                    Assertions.assertThat(bytes).isBetween(8L << 20, 32L << 20);
                    Assertions.assertThat(usage.getCpuPercent()).isPositive()
                            .isCloseTo(percent, Assertions.within(20.0));
                    Assertions.assertThat(usage.getMemoryBytes()).isPositive()
                            .isCloseTo(bytes, Assertions.within(2L << 20));
                }
            } finally {
                instanceApi.deleteInstanceWithHttpInfo(new DeleteInstanceRequest().instanceId(instanceId));
            }
        }
    }

    @Order(90)
    @Nested class LoopbackPublishingBlock {
        @Test
        void automaticPort() throws Exception {
            checkPort(null);
        }

        @Test
        void fixedPort() throws Exception {
            int port;
            try (var probe = new ServerSocket()) {
                probe.bind(new InetSocketAddress("127.0.0.1", 0));
                port = probe.getLocalPort();
            }
            checkPort(port);
        }

        private void checkRestartWithBusyPort(int assigned) throws Exception {
            String name = "MiniCloud-" + instanceId;
            String original = dockerClient.inspectContainerCmd(name).exec().getId();
            instanceApi.stopInstanceWithHttpInfo(new StopInstanceRequest().instanceId(instanceId));
            assertInstanceStateEventually(InstanceState.STOPPED);
            var restart = new StartInstanceRequest().instanceId(instanceId);
            try (var other = new ServerSocket()) {
                other.setReuseAddress(true);
                other.bind(new InetSocketAddress("127.0.0.1", assigned));
                Assertions.assertThatExceptionOfType(ApiException.class)
                        .isThrownBy(() -> instanceApi.startInstanceWithHttpInfo(restart))
                        .satisfies(exception -> Assertions.assertThat(exception.getCode()).isEqualTo(409));
                assertInstanceStateEventually(InstanceState.STOPPED);
            }
            instanceApi.startInstanceWithHttpInfo(restart);
            assertInstanceStateEventually(InstanceState.RUNNING);
            Assertions.assertThat(dockerClient.inspectContainerCmd(name).exec().getId()).isEqualTo(original);
            // The caller must also inspect the live mapping and exchange bytes after retry.
        }

        private void checkPort(Integer requestedPort) throws Exception {
            var request = new CreateInstanceRequest().cpu(1).memory(32).name("echo-" + UUID.randomUUID())
                    .clientToken(UUID.randomUUID().toString()).containerPort(8123).hostPort(requestedPort)
                    .command("/bin/busybox").args(List.of("nc", "-lk", "-p", "8123", "-e", "/bin/cat"));
            var created = instanceApi.createInstance(request);
            instanceId = created.getId();
            int assigned;
            try {
                assertInstanceStateEventually(InstanceState.RUNNING);
                var described = instanceApi.describeInstance(new GetInstanceRequest().instanceId(instanceId));
                Assertions.assertThat(described.getHostAddress()).isEqualTo("127.0.0.1");
                Assertions.assertThat(described.getHostPort()).isEqualTo(requestedPort);
                assigned = described.getAssignedHostPort();
                Assertions.assertThat(assigned).isBetween(1024, 65535);
                if (requestedPort != null) {
                    Assertions.assertThat(assigned).isEqualTo(requestedPort);
                    checkRestartWithBusyPort(assigned);
                }
                var bindings = dockerClient.inspectContainerCmd("MiniCloud-" + instanceId)
                        .exec().getNetworkSettings().getPorts().getBindings();
                var published = bindings.get(com.github.dockerjava.api.model.ExposedPort.tcp(8123));
                Assertions.assertThat(published).hasSize(1);
                Assertions.assertThat(published[0].getHostIp()).isEqualTo("127.0.0.1");
                Assertions.assertThat(published[0].getHostPortSpec()).isEqualTo(Integer.toString(assigned));
                var replay = instanceApi.createInstance(request);
                Assertions.assertThat(replay.getId()).isEqualTo(instanceId);
                Assertions.assertThat(replay.getAssignedHostPort()).isEqualTo(assigned);
                Assertions.assertThatExceptionOfType(ApiException.class)
                        .isThrownBy(() -> instanceApi.createInstance(request.containerPort(8124)))
                        .satisfies(exception -> Assertions.assertThat(exception.getCode()).isEqualTo(409));
                Assertions.assertThatExceptionOfType(ApiException.class)
                        .isThrownBy(() -> instanceApi.createInstance(request.name("other-" + UUID.randomUUID())
                                .clientToken(UUID.randomUUID().toString()).hostPort(assigned)))
                        .satisfies(exception -> Assertions.assertThat(exception.getCode()).isEqualTo(409));
                Awaitility.await().atMost(Duration.ofSeconds(15)).ignoreExceptions().until(() -> {
                    try (var socket = new Socket()) {
                        socket.connect(new InetSocketAddress("127.0.0.1", assigned), 1000);
                        socket.setSoTimeout(1000);
                        socket.getOutputStream().write(42);
                        return socket.getInputStream().read() == 42;
                    }
                });
            } finally {
                instanceApi.deleteInstanceWithHttpInfo(new DeleteInstanceRequest().instanceId(instanceId));
            }
            Awaitility.await().atMost(Duration.ofSeconds(15)).ignoreExceptions().until(() -> {
                try (var probe = new ServerSocket()) {
                    probe.setReuseAddress(true);
                    probe.bind(new InetSocketAddress("127.0.0.1", assigned));
                    return true;
                }
            });
        }
    }

    @Order(100)
    @Nested class ReadinessBlock {
        @Test
        void anExitedProcessCannotReportReadyOrExposeItsOutput() throws Exception {
            var request = new CreateInstanceRequest().cpu(1).memory(32).name("failed-" + UUID.randomUUID())
                    .command("/bin/sh").args(List.of("-c", "echo synthetic-detail >&2; sleep 1; exit 17"));
            String id = instanceApi.createInstance(request).getId();
            try {
                Awaitility.await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                    var response = instanceApi.describeInstance(new GetInstanceRequest().instanceId(id));
                    Assertions.assertThat(response.getReadiness()).isEqualTo("NOT_READY");
                    Assertions.assertThat(response.getReadinessReason()).isEqualTo("FAILED");
                    Assertions.assertThat(dockerClient.inspectContainerCmd("MiniCloud-" + id).exec()
                            .getState().getExitCodeLong()).isEqualTo(17L);
                });
            } finally {
                instanceApi.deleteInstanceWithHttpInfo(new DeleteInstanceRequest().instanceId(id));
            }
        }
    }

    @Order(110)
    @Nested class V1LifecycleBlock {
        @Test
        void generatedClientMutatesOnlyTheExactResource() throws Exception {
            String name = "i-" + UUID.randomUUID();
            var created = instanceApi.createInstanceV1(new CreateInstanceRequest().name(name).cpu(1).memory(32));
            String id = created.getId();
            boolean deleted = false;
            try {
                waitForState(id, InstanceState.RUNNING);
                Assertions.assertThatExceptionOfType(ApiException.class)
                        .isThrownBy(() -> instanceApi.deleteInstanceV1(name))
                        .satisfies(error -> Assertions.assertThat(error.getCode()).isEqualTo(404));
                Assertions.assertThat(instanceApi.stopInstanceV1WithHttpInfo(id).getStatusCode()).isEqualTo(202);
                waitForState(id, InstanceState.STOPPED);
                Assertions.assertThat(instanceApi.startInstanceV1WithHttpInfo(id).getStatusCode()).isEqualTo(202);
                waitForState(id, InstanceState.RUNNING);
                Assertions.assertThat(instanceApi.deleteInstanceV1WithHttpInfo(id).getStatusCode()).isEqualTo(204);
                deleted = true;
                Assertions.assertThatExceptionOfType(ApiException.class)
                        .isThrownBy(() -> instanceApi.describeInstanceV1(id))
                        .satisfies(error -> Assertions.assertThat(error.getCode()).isEqualTo(404));
            } finally {
                if (!deleted) {
                    instanceApi.deleteInstanceWithHttpInfo(new DeleteInstanceRequest().instanceId(id));
                }
            }
        }

        private void waitForState(String id, InstanceState state) {
            Awaitility.await().atMost(ASYNC_OPERATION_TIMEOUT).pollInterval(ASYNC_OPERATION_POLL_INTERVAL)
                    .until(() -> instanceApi.describeInstanceV1(id).getState() == state);
        }
    }

    @Order(120)
    @Nested class DiagnosticsBlock {
        @Test
        void readsBothStreamsWithinBoundsAfterExit() throws Exception {
            String id = create(List.of("-c", "echo first; sleep 1; echo second >&2; sleep 1; echo third; exit 17"));
            try {
                awaitOutcome(id, "EXITED");
                var all = instanceApi.diagnoseInstanceV1(id, null, null);
                Assertions.assertThat(all.getExitCode()).isEqualTo(17);
                Assertions.assertThat(all.getLogsAvailable()).isTrue();
                Assertions.assertThat(all.getTruncated()).isFalse();
                Assertions.assertThat(all.getEntries()).extracting(entry -> entry.getStream() + ":" + entry.getMessage())
                        .containsExactly("stdout:first", "stderr:second", "stdout:third");
                var newest = instanceApi.diagnoseInstanceV1(id, 1, null);
                Assertions.assertThat(newest.getTruncated()).isTrue();
                Assertions.assertThat(newest.getEntries()).singleElement()
                        .satisfies(entry -> Assertions.assertThat(entry.getMessage()).isEqualTo("third"));
                var since = instanceApi.diagnoseInstanceV1(id, null, all.getEntries().get(1).getTimestamp());
                Assertions.assertThat(since.getEntries()).containsExactlyElementsOf(all.getEntries().subList(1, 3));
            } finally {
                instanceApi.deleteInstanceV1WithHttpInfo(id);
            }
        }

        @Test
        void separatesSilentExitFromACommandThatCannotStart() throws Exception {
            String silent = create(List.of("-c", "exit 0"));
            String broken = instanceApi.createInstanceV1(new CreateInstanceRequest().cpu(1).memory(32)
                    .name("diagnostics-" + UUID.randomUUID()).command("/no/such/executable")).getId();
            try {
                awaitOutcome(silent, "EXITED");
                Assertions.assertThat(instanceApi.diagnoseInstanceV1(silent, null, null).getEntries()).isEmpty();
                awaitOutcome(broken, "START_FAILED");
                var response = instanceApi.diagnoseInstanceV1(broken, null, null);
                Assertions.assertThat(response.getExitCode()).isEqualTo(127);
                Assertions.assertThat(response.toString()).doesNotContain("runc create", "OCI runtime", "/no/such/executable");
            } finally {
                instanceApi.deleteInstanceV1WithHttpInfo(silent);
                instanceApi.deleteInstanceV1WithHttpInfo(broken);
            }
        }

        private String create(List<String> args) throws ApiException {
            return instanceApi.createInstanceV1(new CreateInstanceRequest().cpu(1).memory(32)
                    .name("diagnostics-" + UUID.randomUUID()).command("/bin/sh").args(args)).getId();
        }

        private void awaitOutcome(String id, String outcome) {
            // The row settles to STOPPED before deletion is accepted.
            Awaitility.await().atMost(ASYNC_OPERATION_TIMEOUT).pollInterval(ASYNC_OPERATION_POLL_INTERVAL)
                    .until(() -> instanceApi.describeInstanceV1(id).getState() != InstanceState.STARTING
                            && outcome.equals(instanceApi.diagnoseInstanceV1(id, null, null).getOutcome().getValue()));
        }
    }

    @SneakyThrows
    private void assertInstanceStateEventually(InstanceState expectedState) {
        Awaitility.await("instance " + instanceId + " to become " + expectedState)
                .atMost(ASYNC_OPERATION_TIMEOUT)
                .pollInterval(ASYNC_OPERATION_POLL_INTERVAL)
                .untilAsserted(() -> {
                    Instance described = instanceApi.describeInstance(
                            new GetInstanceRequest().instanceId(instanceId)
                    );
                    Assertions.assertThat(described.getState())
                            .as("described instance: %s", described)
                            .isEqualTo(expectedState);
                });
    }

    @SneakyThrows
    private void assertInstanceDeletedEventually() {
        Awaitility.await("instance " + instanceId + " to be deleted")
                .atMost(ASYNC_OPERATION_TIMEOUT)
                .pollInterval(ASYNC_OPERATION_POLL_INTERVAL)
                .untilAsserted(() -> {
                    List<Instance> remaining = instanceApi.listInstances();
                    Assertions.assertThat(remaining)
                            .as("remaining instances: %s", remaining)
                            .noneMatch(instance -> instance.getId().equals(instanceId));
                });
    }

    private void assertInstanceEqualExceptState(Instance instance1, Instance instance2) {
        Assertions.assertThat(instance1.getCpu()).isEqualTo(instance2.getCpu());
        Assertions.assertThat(instance1.getId()).isEqualTo(instance2.getId());
        Assertions.assertThat(instance1.getName()).isEqualTo(instance2.getName());
        Assertions.assertThat(instance1.getMemory()).isEqualTo(instance2.getMemory());
    }

    @SneakyThrows
    private String setupAuth() {
        AuthWebServiceComponent authWebServiceComponent = DaggerAuthWebServiceComponent.create();
        authWebServiceComponent.storeInitializer().initialize();
        authWebService = new AuthWebService(authWebServiceComponent).create();
        authWebService.start(0);

        ApiClient apiClient = new ApiClient();
        apiClient.updateBaseUri("http://localhost:" + authWebService.port());
        UserApi userApi = new UserApi(apiClient);
        String email = "instance-e2e-" + UUID.randomUUID() + "@example.com";
        String password = UUID.randomUUID().toString();

        var user = userApi.createUser(new CreateUserRequest().userEmail(email).password(password));
        var session = userApi.login(new LoginRequest().email(email).password(password));
        Assertions.assertThat(session.getAccountId()).isEqualTo(user.getAccountId());
        Assertions.assertThat(session.getToken()).isNotBlank();
        return session.getToken();
    }
}
