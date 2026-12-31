package jc121f1.integration.testdagger;

import com.github.dockerjava.api.DockerClient;
import dagger.Module;
import dagger.Provides;
import jc121f1.services.auth.AuthService;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.InstanceService;
import jc121f1.services.instance.InstanceServiceImpl;
import jc121f1.services.instance.compute.ComputeBackend;
import jc121f1.services.instance.events.EventBus;
import jc121f1.services.instance.store.InstanceStore;
import jc121f1.services.instance.store.nosql.DynamoDbInstanceStore;
import jc121f1.runtime.StoreInitializer;
import org.assertj.core.util.VisibleForTesting;
import org.mockito.Mockito;

import javax.inject.Singleton;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

@Module
@VisibleForTesting
public class TestServiceModule {
    @Provides
    jc121f1.services.volume.VolumeBackend volumes() {
        return Mockito.mock(jc121f1.services.volume.VolumeBackend.class);
    }

    @Provides @Singleton
    software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient database() {
        return Mockito.mock(software.amazon.awssdk.services.dynamodb.DynamoDbAsyncClient.class);
    }

    @Provides
    java.util.concurrent.Executor executor() {
        return Runnable::run;
    }

    @Provides @Singleton
    StoreInitializer storeInitializer() {
        return Mockito.mock(StoreInitializer.class);
    }

    @Provides @Singleton
    DynamoDbInstanceStore initializableInstanceStore() {
        return Mockito.mock(DynamoDbInstanceStore.class);
    }

    @Provides
    @Singleton
    AuthService authService() {
        return Mockito.mock(AuthService.class);
    }

    @Provides
    @Singleton
    AuthorizationService authorizationService() {
        return Mockito.mock(AuthorizationService.class);
    }

    @Provides
    @Singleton
    ComputeBackend computeBackend() {
        return Mockito.mock(ComputeBackend.class);
    }

    @Provides
    @Singleton
    DockerClient dockerClient() {
        return Mockito.mock(DockerClient.class);
    }

    @Provides
    @Singleton
    Clock clock() {
        return Clock.fixed(
                Instant.parse("2026-01-01T00:00:00Z"),
                ZoneOffset.UTC
        );
    }

    @Provides
    @Singleton
    EventBus eventBus() {
        return Mockito.mock(EventBus.class);
    }

    @Provides
    @Singleton
    InstanceStore instanceStore() {
        return Mockito.mock(InstanceStore.class);
    }

    @Provides
    @Singleton
    InstanceServiceImpl managedInstanceService(
            Clock clock,
            ComputeBackend computeBackend,
            EventBus events,
            InstanceStore instanceStore,
            AuthorizationService authorizationService) {

        return new InstanceServiceImpl(clock, computeBackend, events, instanceStore, authorizationService);
    }

    @Provides
    @Singleton
    InstanceService instanceService(InstanceServiceImpl service) {
        return service;
    }
}
