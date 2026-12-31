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

                get("v1/audit", ctx -> ctx.header("Cache-Control", "no-store").json(component.auditJournal().query(
                        component.authorization(), jc121f1.model.auth.AuthContext.require(ctx),
                        ctx.queryParam("from"), ctx.queryParam("through"))));
                path("v1/instances", () -> {
                    get(handlers::listV1);
                    post(InstanceV1Errors.withHttpErrors(handlers::createV1));
                    get("{instanceId}", handlers::getV1);
                    get("{instanceId}/diagnostics", handlers::diagnoseV1);
                    get("{instanceId}/metrics", ctx -> ctx.header("Cache-Control", "no-store").json(
                            component.usageReader().read(jc121f1.model.auth.AuthContext.require(ctx), ctx.pathParam("instanceId"))));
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
