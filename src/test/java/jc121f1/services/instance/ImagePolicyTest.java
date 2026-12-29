package jc121f1.services.instance;

import jc121f1.services.instance.exceptions.ValidationException;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;

import java.util.Set;

class ImagePolicyTest {
    @Test
    void exactMatchOnlyWithExplicitlyApprovedDefault() {
        var allowed = Set.of("app:v1", "registry:5000/team/app:v2");
        var policy = new ImagePolicy("app:v1", allowed);
        Assertions.assertThat(policy.select(null)).isEqualTo("app:v1");
        Assertions.assertThat(policy.select("registry:5000/team/app:v2")).isEqualTo("registry:5000/team/app:v2");
        for (String rejected : Set.of("app", "APP:v1", "app:v1 ", "app:v1:latest", "")) {
            Assertions.assertThatThrownBy(() -> policy.select(rejected)).isInstanceOf(ValidationException.class);
        }
        Assertions.assertThatThrownBy(() -> new ImagePolicy("unapproved", allowed))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
