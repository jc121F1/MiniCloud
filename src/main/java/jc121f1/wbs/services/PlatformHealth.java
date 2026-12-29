package jc121f1.wbs.services;

import io.javalin.http.Context;
import io.javalin.http.HandlerType;
import io.javalin.security.RouteRole;
import jc121f1.dagger.instance.InstanceWebServiceComponent;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** A local supervisor can check liveness even while the session store is unavailable. */
final class PlatformHealth {
    enum Probe implements RouteRole { LOCAL }

    private final Runnable dependencies;
    private Attempt active;

    private record Attempt(long deadline, CompletableFuture<Void> finished) { }

    PlatformHealth(InstanceWebServiceComponent component) {
        this(() -> {
            component.dockerClient().pingCmd().exec();
            // Read a fixed, non-instance key through the same table and client as the service.
            component.instanceStore().get("platform-health-probe", true).join();
        });
    }

    PlatformHealth(Runnable dependencies) {
        this.dependencies = dependencies;
    }

    static boolean localProbe(Context context) {
        if (context.method() != HandlerType.GET || !context.routeRoles().contains(Probe.LOCAL)) {
            return false;
        }
        String peer = context.req().getRemoteAddr();
        return "127.0.0.1".equals(peer) || "::1".equals(peer) || "0:0:0:0:0:0:0:1".equals(peer);
    }

    void handle(Context context) {
        boolean ready = ready(1000);
        context.header("Cache-Control", "no-store").status(ready ? 200 : 503)
                .json(Map.of("live", true, "ready", ready));
    }

    boolean ready(long timeoutMillis) {
        try {
            Attempt attempt = check(timeoutMillis);
            long remaining = attempt.deadline() - System.nanoTime();
            if (remaining <= 0) {
                return false;
            }
            attempt.finished().get(remaining, TimeUnit.NANOSECONDS);
            return attempt.deadline() - System.nanoTime() > 0;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException unavailable) {
            return false;
        }
    }

    private synchronized Attempt check(long timeoutMillis) {
        // Keep a timed-out operation in flight until the underlying SDK finishes. Repeated
        // probes cannot pile up work or replace a still-running call with another one.
        if (active == null || active.finished().isDone()) {
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
            active = new Attempt(deadline, CompletableFuture.runAsync(dependencies, Thread::startVirtualThread));
        }
        return active;
    }
}
