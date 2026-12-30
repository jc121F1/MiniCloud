package jc121f1.model.auth.api.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.javalin.openapi.OpenApiIgnore;
import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

import javax.annotation.Nullable;

/** Create-user input; the shape flag is transport metadata and never part of the public API. */
public record CreateUserRequest(
        @NotBlank(message = "required") String userEmail,
        @NotBlank(message = "required") String password,
        @Nullable String accountId,
        @JsonIgnore @OpenApiIgnore boolean invalidShape
) {
    @Builder
    public CreateUserRequest(String userEmail, String password, @Nullable String accountId) {
        this(userEmail, password, accountId, false);
    }
}
