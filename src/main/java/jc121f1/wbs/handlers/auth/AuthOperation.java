package jc121f1.wbs.handlers.auth;

import io.javalin.security.RouteRole;

public enum AuthOperation implements RouteRole {
    PUBLIC,
    CREATE_USER,
    DESCRIBE_USER,
    DELETE_USER,
    LIST_CREDENTIALS,
    CREATE_KEY_PAIR,
    LIST_KEY_PAIRS,
    DELETE_KEY_PAIR,
    INVALIDATE_CREDENTIAL,
    TRANSFER_OWNERSHIP
}
