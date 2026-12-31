package jc121f1.wbs.services;

import io.javalin.Javalin;
import jc121f1.dagger.auth.AuthWebServiceComponent;
import jc121f1.wbs.WebService;
import jc121f1.wbs.WebServiceBootstrap;
import jc121f1.wbs.handlers.auth.AuthOperation;
import jc121f1.wbs.handlers.auth.AuthHandlers;
import jc121f1.wbs.exceptions.MiniCloudExceptionMapper;

import javax.inject.Inject;

import static io.javalin.apibuilder.ApiBuilder.get;
import static io.javalin.apibuilder.ApiBuilder.path;
import static io.javalin.apibuilder.ApiBuilder.post;

public class AuthWebService extends WebService {
    private static final String HOSTNAME = "auth";
    private static final int PORT = 7071;
    private final AuthWebServiceComponent component;

    @Inject
    public AuthWebService(AuthWebServiceComponent component) {
        super(component.jmDNSManager());
        this.component = component;
    }

    @Override
    protected int getPort() {
        return PORT;
    }

    @Override
    public Javalin create() {
        AuthHandlers handlers = component.authHandlers();
        Boolean disableJmDNS = component.disableJmDNS();
        MiniCloudExceptionMapper exceptionMapper = component.exceptionMapper();
        return WebServiceBootstrap.create(new WebServiceBootstrap.Options(
                "OpenAPI", true, exceptionMapper, component.jmDNSManager(), disableJmDNS, HOSTNAME, PORT), config -> {
            config.routes.beforeMatched(component.authAuthorizationHandler());
            config.routes.apiBuilder(() -> {
                get(component.rootHandler());
                path("users", () -> {
                    post("create", handlers::createUser, AuthOperation.CREATE_USER);
                    post("describe", handlers::getUser, AuthOperation.DESCRIBE_USER);
                    post("delete", handlers::deleteUser, AuthOperation.DELETE_USER);
                    post("transfer-ownership", handlers::transferOwnership, AuthOperation.TRANSFER_OWNERSHIP);
                    post("login", handlers::login);
                });
                path("key-pairs", () -> {
                    get(ctx -> component.keyPairHandlers().list(ctx), AuthOperation.LIST_KEY_PAIRS);
                    post(ctx -> component.keyPairHandlers().create(ctx), AuthOperation.CREATE_KEY_PAIR);
                    io.javalin.apibuilder.ApiBuilder.delete("{id}", ctx -> component.keyPairHandlers().delete(ctx),
                            AuthOperation.DELETE_KEY_PAIR);
                });
                path("credentials", () -> {
                    get(handlers::listCredentials, AuthOperation.LIST_CREDENTIALS);
                    post("generate", handlers::generateCredential);
                    post("exchange", handlers::exchangeServiceCredential);
                    post("invalidate", handlers::invalidateCredential, AuthOperation.INVALIDATE_CREDENTIAL);
                });
            });
        });
    }
}
