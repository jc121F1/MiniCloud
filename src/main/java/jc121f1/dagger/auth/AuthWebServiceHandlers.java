package jc121f1.dagger.auth;

import jc121f1.wbs.handlers.auth.AuthAuthorizationHandler;
import jc121f1.wbs.handlers.RootHandler;

public interface AuthWebServiceHandlers extends AuthHandlers {
    RootHandler rootHandler();
    jc121f1.wbs.handlers.auth.KeyPairHandlers keyPairHandlers();
    jc121f1.wbs.handlers.auth.AuthHandlers authHandlers();
    AuthAuthorizationHandler authAuthorizationHandler();
}
