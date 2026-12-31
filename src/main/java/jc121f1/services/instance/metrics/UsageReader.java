package jc121f1.services.instance.metrics;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.Statistics;
import jc121f1.model.auth.dao.AuthenticatedSession;
import jc121f1.model.authz.ResourceReference;
import jc121f1.services.authz.AuthorizationService;
import jc121f1.services.instance.authorization.InstanceAction;
import jc121f1.services.instance.authorization.InstanceResourceType;
import jc121f1.services.instance.compute.docker.DockerComputeBackend;
import jc121f1.services.instance.exceptions.ResourceNotFoundException;
import jc121f1.services.instance.store.InstanceStore;

import javax.inject.Inject;
import javax.inject.Singleton;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Never queue or hold a lifecycle lock while Docker samples a container. */
@Singleton
public final class UsageReader {
    private static final Usage UNAVAILABLE = new Usage(null, null);
    private final Semaphore slots = new Semaphore(4);
    private final DockerClient docker;
    private final InstanceStore store;
    private final AuthorizationService authorization;
    private final Executor executor;

    public record Usage(Double cpuPercent, Long memoryBytes) { }

    @Inject
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "EI_EXPOSE_REP2",
            justification = "Injected dependencies are shared across requests.")
    public UsageReader(DockerClient docker, InstanceStore store, AuthorizationService authorization, Executor executor) {
        this.docker = docker;
        this.store = store;
        this.authorization = authorization;
        this.executor = executor;
    }

    public Usage read(AuthenticatedSession caller, String id) {
        var instance = store.get(id, true).join().orElseThrow(() -> new ResourceNotFoundException("Instance not found"));
        var action = InstanceAction.DESCRIBE;
        authorization.authorize(caller, action, ResourceReference.of(action.service(), instance.accountId(),
                InstanceResourceType.INSTANCE, instance.id()));
        if (!slots.tryAcquire()) {
            return UNAVAILABLE;
        }
        try {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    return sample(instance.id(), instance.imageDigest());
                } finally {
                    slots.release();
                }
            }, executor).completeOnTimeout(UNAVAILABLE, 3, TimeUnit.SECONDS).exceptionally(error -> UNAVAILABLE).join();
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            slots.release();
            return UNAVAILABLE;
        }
    }

    private Usage sample(String id, String digest) {
        // A rootless daemon without a cgroup driver may report the whole host to every tenant.
        var daemon = docker.infoCmd().exec();
        if (!java.util.Set.of("systemd", "cgroupfs").contains(daemon.getCGroupDriver())
                || !Boolean.TRUE.equals(daemon.getMemoryLimit())) {
            return UNAVAILABLE;
        }
        var info = docker.inspectContainerCmd("MiniCloud-" + id).exec();
        var labels = info.getConfig().getLabels();
        if (labels == null || !Boolean.TRUE.equals(info.getState().getRunning())
                || !id.equals(labels.get(DockerComputeBackend.INSTANCE_LABEL_KEY))
                || (digest != null && !digest.equals(info.getImageId()))) {
            return UNAVAILABLE;
        }
        var result = new CompletableFuture<Usage>();
        try (var callback = new ResultCallback.Adapter<Statistics>() {
            @Override
            public void onNext(Statistics stats) {
                result.complete(convert(stats));
            }

            @Override
            public void onError(Throwable error) {
                result.complete(UNAVAILABLE);
            }
        }) {
            docker.statsCmd(info.getId()).withNoStream(true).exec(callback);
            return result.completeOnTimeout(UNAVAILABLE, 2500, TimeUnit.MILLISECONDS).join();
        } catch (IOException unavailable) {
            return UNAVAILABLE;
        }
    }

    public static Usage convert(Statistics stats) {
        Long memory = stats.getMemoryStats() == null ? null : stats.getMemoryStats().getUsage();
        var current = stats.getCpuStats();
        var previous = stats.getPreCpuStats();
        Double cpu = null;
        if (current != null && previous != null) {
            var after = current.getCpuUsage();
            var before = previous.getCpuUsage();
            Long total = after == null ? null : after.getTotalUsage();
            Long prior = before == null ? null : before.getTotalUsage();
            Long system = current.getSystemCpuUsage();
            Long baseline = previous.getSystemCpuUsage();
            Long cpus = current.getOnlineCpus();
            if (total != null && prior != null && system != null && baseline != null && cpus != null
                    && system > baseline && total >= prior && cpus > 0) {
                cpu = 100.0 * (total - prior) / (system - baseline) * cpus;
            }
        }
        return new Usage(cpu, memory);
    }
}
