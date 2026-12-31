package jc121f1.wbs.exceptions;

import io.javalin.http.Context;
import jc121f1.wbs.exceptions.customererrors.ConflictError;
import jc121f1.wbs.exceptions.customererrors.CustomerFacingError;
import jc121f1.wbs.exceptions.customererrors.InternalServerError;
import jc121f1.wbs.exceptions.customererrors.ResourceNotFoundError;
import jc121f1.wbs.exceptions.customererrors.ValidationError;
import jc121f1.wbs.exceptions.customererrors.UnauthorizedError;
import jc121f1.wbs.exceptions.customererrors.ForbiddenError;


import javax.inject.Inject;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

public class MiniCloudExceptionMapper {

    private static final String RENDERER = MiniCloudExceptionMapper.class.getName() + ".renderer";

    private final Map<Class<? extends RuntimeException>,
            Function<String, CustomerFacingError>> exceptionMap = Map.of(
            jc121f1.services.instance.exceptions.UnauthorizedException.class, UnauthorizedError::new,
            jc121f1.services.instance.exceptions.ValidationException.class, ValidationError::new,
            jc121f1.services.instance.quota.QuotaExceededException.class, ConflictError::new,
            jc121f1.services.instance.exceptions.ConflictException.class, ConflictError::new,
            jc121f1.services.instance.exceptions.ResourceNotFoundException.class, ResourceNotFoundError::new,
            jc121f1.services.authz.exceptions.AuthorizationDeniedException.class, ignored -> new ForbiddenError("Access denied"),
            jc121f1.services.authz.exceptions.PolicyValidationException.class, ValidationError::new,
            jc121f1.services.authz.exceptions.PolicyNotFoundException.class, ResourceNotFoundError::new,
            jc121f1.services.authz.exceptions.PolicyConflictException.class, ConflictError::new
    );

    @Inject
    public MiniCloudExceptionMapper() {
    }

    public static void renderWith(Context ctx, BiConsumer<Context, CustomerFacingError> renderer) {
        ctx.attribute(RENDERER, renderer);
    }

    public void mapException(Exception e, Context ctx) {
        CustomerFacingError translated = translate(e);
        BiConsumer<Context, CustomerFacingError> renderer = ctx.attribute(RENDERER);
        if (renderer != null) {
            renderer.accept(ctx, translated);
            return;
        }
        ctx.status(translated.getStatusCode());
        ctx.json(translated);
    }

    private CustomerFacingError translate(Exception e) {
        if (e instanceof jc121f1.common.validation.RequestValidationException validation) {
            return new ValidationError(validation.getMessage(), validation.violations());
        }
        Function<String, CustomerFacingError> factory = exceptionMap.get(e.getClass());

        return factory == null
                ? new InternalServerError("We cannot process your request right now. Try again later.")
                : factory.apply(e.getMessage());
    }
}
