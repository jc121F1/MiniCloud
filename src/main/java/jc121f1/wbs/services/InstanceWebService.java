package jc121f1.wbs.services;

import io.javalin.Javalin;
import jc121f1.dagger.instance.InstanceWebServiceComponent;
import jc121f1.wbs.WebService;
import jc121f1.wbs.WebServiceBootstrap;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;
import jc121f1.wbs.handlers.RootHandler;
import jc121f1.wbs.handlers.auth.AuthenticateHandler;
import jc121f1.wbs.handlers.instance.InstanceHandlers;
import jc121f1.wbs.handlers.instance.InstanceV1Errors;

import javax.inject.Inject;

import static io.javalin.apibuilder.ApiBuilder.delete;
import static io.javalin.apibuilder.ApiBuilder.get;
import static io.javalin.apibuilder.ApiBuilder.path;
import static io.javalin.apibuilder.ApiBuilder.post;

public class InstanceWebService extends WebService {
    private static final String HOSTNAME = "instance";
    private static final int PORT = 7070;
    private final InstanceWebServiceComponent component;

    @Inject
    public InstanceWebService(InstanceWebServiceComponent component) {
        super(component.jmDNSManager());
        this.component = component;
    }

    @Override
    protected int getPort() {
        return PORT;
    }

    @Override
    public Javalin create() {
        RootHandler rootHandler = component.rootHandler();
        InstanceHandlers handlers = component.instanceHandlers();
        AuthenticateHandler authenticateHandler = component.authenticateHandler();
        //Boolean debug = component.debug();
        Boolean disableJmDNS = component.disableJmDNS();
        MiniCloudExceptionMapper exceptionMapper = component.exceptionMapper();
        return WebServiceBootstrap.create(new WebServiceBootstrap.Options(
                "OpenAPI", true, exceptionMapper, component.jmDNSManager(), disableJmDNS, HOSTNAME, PORT), config -> {
            PlatformHealth health = new PlatformHealth(component);
            config.routes.beforeMatched(context -> {
                InstanceV1Errors.beginIfMatched(context);
                if (!PlatformHealth.localProbe(context)) {
                    authenticateHandler.handle(context);
                }
            });
            config.routes.apiBuilder(() -> {
                get(rootHandler);
                get("health", health::handle, PlatformHealth.Probe.LOCAL);

                var resources = new ResourceHandlers(component);
                get("v1/quotas", resources::quotas);
                get("v1/audit", resources::audit);
                get("v1/volumes", resources::volumes);
                post("v1/snapshots/{source}/{token}", resources::createSnapshot);
                get("v1/snapshots", resources::snapshots);
                delete("v1/snapshots/{id}", resources::deleteSnapshot);
                post("v1/images/{source}/{token}", resources::createImage);
                get("v1/images", resources::images);
                delete("v1/images/{id}", resources::deleteImage);
                post("v1/restores/{source}/{token}", resources::createRestore);
                get("v1/storage", resources::storage);
                post("v1/volumes", resources::createVolume);
                delete("v1/volumes/{id}", resources::deleteVolume);
                get("v1/networks", resources::networks);
                post("v1/networks", resources::createNetwork);
                delete("v1/networks/{id}", resources::deleteNetwork);
                get("v1/networks/{id}/addresses/{source}", resources::address);
                String grant = "v1/networks/{id}/tcp/{source}/{target}/{port}";
                post(grant, resources::allow);
                delete(grant, resources::revoke);
                post(grant + "/suspend", resources::suspend);
                delete(grant + "/suspend", resources::cancel);
                post(grant + "/replace/{replacement}", resources::replace);
                path("v1/instances", () -> {
                    get(handlers::listV1);
                    post(InstanceV1Errors.withHttpErrors(handlers::createV1));
                    get("{instanceId}", handlers::getV1);
                    get("{instanceId}/diagnostics", handlers::diagnoseV1);
                    get("{instanceId}/metrics", resources::metrics);
                    post("{instanceId}/start", InstanceV1Errors.withHttpErrors(handlers::startV1));
                    post("{instanceId}/stop", InstanceV1Errors.withHttpErrors(handlers::stopV1));
                    delete("{instanceId}", InstanceV1Errors.withHttpErrors(handlers::deleteV1));
                });

                path("instances", () -> {
                    get(handlers::list);
                    post(handlers::create);
                    post("delete", handlers::delete);
                    post("stop", handlers::stop);
                    post("start", handlers::start);
                    post("describe", handlers::get);
                });
            });
        });
    }
}
