package jc121f1.dagger.instance;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.core.DefaultDockerClientConfig;
import com.github.dockerjava.core.DockerClientConfig;
import com.github.dockerjava.api.model.AuthConfig;
import com.github.dockerjava.core.DockerClientConfigDelegate;
import com.github.dockerjava.core.DockerClientImpl;
import com.github.dockerjava.httpclient5.ApacheDockerHttpClient;
import dagger.Binds;
import dagger.Module;
import dagger.Provides;
import jc121f1.dagger.qualifiers.DockerHost;
import jc121f1.services.instance.InstanceService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.compute.docker.DockerEventListener;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.store.InstanceStore;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore;
import jc121f1.runtime.RuntimeResources;
import jc121f1.services.authz.AuthorizationService;

import javax.inject.Singleton;
import java.time.Duration;
import java.time.Clock;
import java.time.temporal.ChronoUnit;

@Module
public abstract class InstanceServiceModule {
    @Provides
    public static jc121f1.services.volume.VolumeBackend volumes(DockerClient docker) {
        return new jc121f1.services.volume.DockerVolumes(docker);
    }

    @Binds
    @Singleton
    public abstract InstanceService instanceService(InstanceServiceImpl instanceService);

    @Provides @Singleton
    public static InstanceServiceImpl managedInstanceService(Clock clock, ComputeBackend backend,
            EventBus events, InstanceStore store, AuthorizationService authorization, RuntimeResources resources,
            jc121f1.services.volume.AttachmentCatalog catalog, jc121f1.services.auth.KeyPairService keys) {
        Duration startupDeadline = Duration.ofSeconds(Long.getLong("minicloud.instance.startup-deadline-seconds", 120L));
        Duration shutdownDrainDeadline = Duration.ofSeconds(Long.getLong("minicloud.instance.shutdown-drain-seconds", 5L));
        return resources.own(new InstanceServiceImpl(clock, backend, events, store, authorization,
                        startupDeadline, shutdownDrainDeadline, catalog, keys),
                RuntimeResources.Phase.BACKEND);
    }

    @Provides @Singleton
    public static ComputeBackend computeBackend(DockerComputeBackend backend, DockerClient client,
                                                 DockerEventListener listener, RuntimeResources resources) {
        return resources.ownComposite(backend, client, listener);
    }

    @Binds
    public abstract InstanceStore instanceStore(DynamoDbInstanceStore instanceStore);

    @Provides
    @Singleton
    public static DockerClient dockerClient(@DockerHost String dockerHost,
                                            RuntimeResources resources) {
        DockerClientConfig config = DefaultDockerClientConfig.createDefaultConfigBuilder()
                .withDockerHost(dockerHost)
                .withDockerTlsVerify(false)
                .build();

        ApacheDockerHttpClient client = new ApacheDockerHttpClient.Builder()
                .dockerHost(config.getDockerHost())
                .sslConfig(config.getSSLConfig())
                .maxConnections(100)
                .connectionTimeout(Duration.of(30, ChronoUnit.SECONDS))
                .responseTimeout(Duration.of(45, ChronoUnit.SECONDS))
                .build();

        DockerClient dockerClient;
        try {
            // Pull anonymous public images only. Do not consult ambient registry credentials or helpers.
            dockerClient = DockerClientImpl.getInstance(new DockerClientConfigDelegate(config) {
                @Override
                public AuthConfig effectiveAuthConfig(String imageName) {
                    return null;
                }
            }, client);
        } catch (RuntimeException | Error failure) {
            try {
                client.close();
            } catch (Exception closeFailure) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        return resources.own(dockerClient, RuntimeResources.Phase.BACKEND);
    }

    @Provides @Singleton
    public static DockerEventListener eventListener(
            DockerClient dockerClient,
            EventBus eventBus,
            RuntimeResources resources
    ) {
        return resources.own(new DockerEventListener(dockerClient, eventBus), RuntimeResources.Phase.BACKEND);
    }

}
