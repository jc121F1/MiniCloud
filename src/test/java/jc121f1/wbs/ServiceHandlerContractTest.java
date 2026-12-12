package jc121f1.wbs;

import io.javalin.openapi.HttpMethod;
import io.javalin.openapi.OpenApi;
import jc121f1.wbs.handlers.auth.AuthHandlers;
import jc121f1.wbs.handlers.instance.InstanceHandlers;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceHandlerContractTest {
    @Test
    void auth_handler_group_preserves_endpoint_contracts() throws NoSuchMethodException {
        assertEndpoint(AuthHandlers.class, "createUser", "/users/create", HttpMethod.POST, "createUser");
        assertEndpoint(AuthHandlers.class, "getUser", "/users/describe", HttpMethod.POST, "describeUser");
        assertEndpoint(AuthHandlers.class, "deleteUser", "/users/delete", HttpMethod.POST, "deleteUser");
        assertEndpoint(AuthHandlers.class, "transferOwnership", "/users/transfer-ownership",
                HttpMethod.POST, "transferOwnership");
        assertEndpoint(AuthHandlers.class, "login", "/users/login", HttpMethod.POST, "login");
        assertEndpoint(AuthHandlers.class, "generateCredential", "/credentials/generate",
                HttpMethod.POST, "generateCredential");
        assertEndpoint(AuthHandlers.class, "exchangeServiceCredential", "/credentials/exchange",
                HttpMethod.POST, "exchangeServiceCredential");
        assertEndpoint(AuthHandlers.class, "invalidateCredential", "/credentials/invalidate",
                HttpMethod.POST, "invalidateCredential");
    }

    @Test
    void instance_handler_group_preserves_endpoint_contracts() throws NoSuchMethodException {
        assertEndpoint(InstanceHandlers.class, "create", "/instances", HttpMethod.POST, "createInstance");
        assertEndpoint(InstanceHandlers.class, "get", "/instances/describe", HttpMethod.POST, "describeInstance");
        assertEndpoint(InstanceHandlers.class, "list", "/instances", HttpMethod.GET, "listInstances");
        assertEndpoint(InstanceHandlers.class, "delete", "/instances/delete", HttpMethod.POST, "deleteInstance");
        assertEndpoint(InstanceHandlers.class, "start", "/instances/start", HttpMethod.POST, "startInstance");
        assertEndpoint(InstanceHandlers.class, "stop", "/instances/stop", HttpMethod.POST, "stopInstance");
    }

    private static void assertEndpoint(Class<?> group, String methodName, String path,
                                       HttpMethod httpMethod, String operationId) throws NoSuchMethodException {
        Method endpoint = group.getMethod(methodName, io.javalin.http.Context.class);
        OpenApi contract = endpoint.getAnnotation(OpenApi.class);

        assertThat(contract).as("OpenAPI contract for %s.%s", group.getSimpleName(), methodName).isNotNull();
        assertThat(contract.path()).isEqualTo(path);
        assertThat(contract.methods()).containsExactly(httpMethod);
        assertThat(contract.operationId()).isEqualTo(operationId);
    }
}
